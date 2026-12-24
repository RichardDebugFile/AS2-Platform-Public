#!/usr/bin/env python3
"""Disponibilidad de la plataforma medida desde internet (AS2-169). Solo biblioteca estándar.

  uptime.py medir --url https://as2.example.com --salida uptime.csv --revisiones 14 --hasta 2027-01-09T04:00:00Z
  uptime.py resumen CARPETA --desde 2026-12-26T00:00:00Z --hasta 2027-01-09T04:00:00Z

El tiempo se divide en ranuras de 5 minutos. Cada ranura queda OK, CAIDA o SIN_DATO (no se midió, o falló
la red de quien mide). El porcentaje se calcula solo con las ranuras medidas.
"""
import argparse
import csv
import pathlib
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime, timedelta, timezone

SLOT = timedelta(minutes=5)
CONFIRM_SECONDS = 20
TIMEOUT = 15
CONTROL = "https://api.github.com/zen"
FIELDS = ["ranura_utc", "resultado", "ms", "detalle"]


class NoRedirect(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, *args, **kwargs):
        return None


OPENER = urllib.request.build_opener(NoRedirect)


def fetch(url):
    """Código HTTP y cuerpo, sin seguir redirecciones."""
    request = urllib.request.Request(url, headers={"User-Agent": "as2-uptime"})
    try:
        with OPENER.open(request, timeout=TIMEOUT) as response:
            return response.status, response.read().decode("utf-8", "replace")
    except urllib.error.HTTPError as error:
        with error:
            return error.code, ""


def check(url):
    """Las mismas comprobaciones que hace el despliegue. Devuelve (milisegundos de la consola, fallo o None)."""
    try:
        status, _ = fetch(url.replace("https://", "http://", 1) + "/")
        if status != 301:
            return None, f"HTTP respondió {status} en lugar de redirigir"
        start = time.monotonic()
        status, page = fetch(url + "/")
        elapsed = round((time.monotonic() - start) * 1000)
        if status != 200 or 'id="root"' not in page:
            return elapsed, f"la consola respondió {status}"
        status, _ = fetch(url + "/api/partners")
        return elapsed, None if status == 401 else f"la API sin sesión respondió {status}"
    except OSError as error:
        return None, f"sin respuesta: {getattr(error, 'reason', None) or error}"


def network_works():
    try:
        return fetch(CONTROL)[0] < 500
    except OSError:
        return False


def measure(url):
    """Una caída solo cuenta si se repite y quien mide tiene red."""
    elapsed, failure = check(url)
    if failure:
        time.sleep(CONFIRM_SECONDS)
        elapsed, failure = check(url)
    if not failure:
        return "OK", elapsed, ""
    return ("CAIDA" if network_works() else "SIN_DATO"), elapsed, failure


def slot_of(moment):
    return moment - timedelta(minutes=moment.minute % 5, seconds=moment.second, microseconds=moment.microsecond)


def utc_now():
    return datetime.now(timezone.utc)


def text(moment):
    return moment.strftime("%Y-%m-%dT%H:%M:%SZ")


def instant(value):
    return datetime.strptime(value, "%Y-%m-%dT%H:%M:%SZ").replace(tzinfo=timezone.utc)


def record(url, output, checks, until):
    with open(output, "w", newline="", encoding="utf-8") as file:
        writer = csv.writer(file)
        writer.writerow(FIELDS)
        for number in range(checks):
            if utc_now() >= until:
                print("La ventana de medición terminó.")
                break
            slot = slot_of(utc_now())
            row = [text(slot), *measure(url)]
            writer.writerow(row)
            file.flush()
            print(*row, flush=True)
            if number < checks - 1:
                time.sleep(max(0.0, (slot + SLOT - utc_now()).total_seconds()))


def load(folder, start, end):
    """Una fila por ranura. Si dos ejecuciones midieron la misma, basta con que una haya respondido."""
    rank = {"SIN_DATO": 0, "CAIDA": 1, "OK": 2}
    slots = {}
    for path in sorted(pathlib.Path(folder).rglob("*.csv")):
        with open(path, newline="", encoding="utf-8") as file:
            for row in csv.DictReader(file):
                slot = instant(row["ranura_utc"])
                if start <= slot < end and (slot not in slots or rank[row["resultado"]] > rank[slots[slot]["resultado"]]):
                    slots[slot] = row
    return slots


def outages(slots):
    """Caídas seguidas agrupadas: [(inicio, número de ranuras, detalle)]."""
    groups = []
    for slot in sorted(s for s, row in slots.items() if row["resultado"] == "CAIDA"):
        if groups and slot == groups[-1][0] + SLOT * groups[-1][1]:
            groups[-1][1] += 1
        else:
            groups.append([slot, 1, slots[slot]["detalle"]])
    return groups


def summary(slots, start, end):
    expected = int((end - start) / SLOT)
    up = [row for row in slots.values() if row["resultado"] == "OK"]
    down = sum(row["resultado"] == "CAIDA" for row in slots.values())
    measured = len(up) + down
    lines = [f"Ventana: {text(start)} a {text(end)} ({expected} ranuras de 5 minutos)",
             f"Medidas: {measured} ({percent(measured, expected)}); sin dato: {expected - measured}",
             f"Disponibilidad: {percent(len(up), measured)} ({len(up)} de {measured})"]
    times = sorted(int(row["ms"]) for row in up)
    if times:
        lines.append(f"Respuesta de la consola: mediana {times[len(times) // 2]} ms, "
                     f"p95 {times[min(len(times) - 1, int(len(times) * 0.95))]} ms")
    lines += [f"Caída: {text(slot)}, unos {count * 5} minutos ({detail})" for slot, count, detail in outages(slots)]
    return lines


def percent(part, total):
    return "sin datos" if total == 0 else f"{100 * part / total:.2f} %".replace(".", ",")


def main(arguments=None):
    parser = argparse.ArgumentParser(description="Disponibilidad de la plataforma")
    commands = parser.add_subparsers(dest="command", required=True)
    probe = commands.add_parser("medir")
    probe.add_argument("--url", required=True)
    probe.add_argument("--salida", required=True)
    probe.add_argument("--revisiones", type=int, default=1)
    probe.add_argument("--hasta", type=instant, required=True)
    report = commands.add_parser("resumen")
    report.add_argument("carpeta")
    report.add_argument("--desde", type=instant, required=True)
    report.add_argument("--hasta", type=instant, required=True)
    options = parser.parse_args(arguments)
    if options.command == "medir":
        record(options.url.rstrip("/"), options.salida, options.revisiones, options.hasta)
        return
    start, end = slot_of(options.desde), slot_of(min(options.hasta, utc_now()))
    if end <= start:
        sys.exit("La ventana todavía no empezó.")
    print(*summary(load(options.carpeta, start, end), start, end), sep="\n")


if __name__ == "__main__":
    main()

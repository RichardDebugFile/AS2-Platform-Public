"""Pruebas de la medición de disponibilidad (solo biblioteca estándar)."""
import os
import pathlib
import sys
import tempfile
import unittest
from datetime import timedelta
from unittest import mock

sys.path.insert(0, os.path.dirname(__file__))
import uptime  # noqa: E402

URL = "https://as2.example.com"
GOOD = {"http://as2.example.com/": (301, ""), URL + "/": (200, '<div id="root"></div>'),
        URL + "/api/partners": (401, "")}


class CheckTest(unittest.TestCase):
    def check(self, **changes):
        answers = {**GOOD, **changes.get("answers", {})}
        with mock.patch.object(uptime, "fetch", side_effect=answers.__getitem__):
            return uptime.check(URL)

    def test_todo_responde(self):
        self.assertIsNone(self.check()[1])

    def test_cada_comprobacion_puede_fallar(self):
        for path, answer, expected in (("http://as2.example.com/", (200, ""), "redirigir"),
                                       (URL + "/", (502, ""), "consola respondió 502"),
                                       (URL + "/api/partners", (503, ""), "respondió 503")):
            with self.subTest(expected):
                self.assertIn(expected, self.check(answers={path: answer})[1])

    def test_sin_conexion(self):
        with mock.patch.object(uptime, "fetch", side_effect=TimeoutError("timed out")):
            self.assertEqual(uptime.check(URL), (None, "sin respuesta: timed out"))


@mock.patch.object(uptime.time, "sleep")
class MeasureTest(unittest.TestCase):
    def test_un_fallo_aislado_no_es_una_caida(self, _):
        with mock.patch.object(uptime, "check", side_effect=[(None, "x"), (40, None)]):
            self.assertEqual(uptime.measure(URL), ("OK", 40, ""))

    def test_caida_confirmada_solo_si_quien_mide_tiene_red(self, _):
        for network, expected in ((True, "CAIDA"), (False, "SIN_DATO")):
            with mock.patch.object(uptime, "check", return_value=(None, "x")), \
                    mock.patch.object(uptime, "network_works", return_value=network):
                self.assertEqual(uptime.measure(URL), (expected, None, "x"))

    def test_no_mide_despues_de_la_ventana(self, _):
        with tempfile.TemporaryDirectory() as folder, mock.patch.object(uptime, "measure") as measure:
            output = os.path.join(folder, "u.csv")
            uptime.record(URL, output, 3, uptime.utc_now() - timedelta(seconds=1))
            measure.assert_not_called()
            self.assertEqual(pathlib.Path(output).read_text(encoding="utf-8").strip(), ",".join(uptime.FIELDS))


class SummaryTest(unittest.TestCase):
    def test_une_ejecuciones_y_no_cuenta_lo_que_no_se_midio(self):
        start = uptime.instant("2026-12-26T10:00:00Z")
        end = start + timedelta(minutes=50)
        with tempfile.TemporaryDirectory() as folder:
            head = ",".join(uptime.FIELDS)
            pathlib.Path(folder, "a.csv").write_text(
                f"{head}\n2026-12-26T09:55:00Z,CAIDA,,antes de la ventana\n2026-12-26T10:00:00Z,OK,30,\n"
                "2026-12-26T10:05:00Z,CAIDA,,x\n2026-12-26T10:10:00Z,CAIDA,,x\n2026-12-26T10:15:00Z,CAIDA,,x\n",
                encoding="utf-8")
            pathlib.Path(folder, "b.csv").write_text(
                f"{head}\n2026-12-26T10:15:00Z,OK,50,\n2026-12-26T10:20:00Z,OK,70,\n2026-12-26T10:25:00Z,SIN_DATO,,red\n",
                encoding="utf-8")
            lines = uptime.summary(uptime.load(folder, start, end), start, end)
        self.assertIn("(10 ranuras", lines[0])
        self.assertEqual(lines[1], "Medidas: 5 (50,00 %); sin dato: 5")
        self.assertEqual(lines[2], "Disponibilidad: 60,00 % (3 de 5)")
        self.assertIn("mediana 50 ms", lines[3])
        self.assertEqual(lines[4:], ["Caída: 2026-12-26T10:05:00Z, unos 10 minutos (x)"])

    def test_sin_mediciones(self):
        start = uptime.instant("2026-12-26T10:00:00Z")
        self.assertIn("Disponibilidad: sin datos (0 de 0)", uptime.summary({}, start, start + timedelta(hours=1)))


if __name__ == "__main__":
    unittest.main()

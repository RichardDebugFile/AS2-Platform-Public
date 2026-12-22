import { Skeleton } from "antd";
import type { ReactNode } from "react";

/**
 * Carga y vacío de una tabla (HU-25, AS2-148). En la primera carga, sin filas todavía, se muestra un
 * esqueleto en lugar de "no hay datos" bajo el indicador; al recargar con filas se mantienen a la vista
 * con el indicador encima.
 */
export function tableStates(loading: boolean, rows: number, empty: ReactNode) {
    const first = loading && rows === 0;
    return {
        loading: loading && rows > 0,
        locale: {
            emptyText: first ? (
                <div data-testid="table-skeleton" aria-busy="true">
                    <Skeleton active title={false} paragraph={{ rows: 5 }} />
                </div>
            ) : (
                empty
            ),
        },
    };
}

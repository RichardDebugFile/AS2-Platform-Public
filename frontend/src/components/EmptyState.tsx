import { Button, Empty } from "antd";
import type { ReactNode } from "react";

interface Props {
    /** Qué falta, en lenguaje del operador. */
    message: string;
    /** Siguiente paso posible; sin él solo se muestra el mensaje. */
    actionLabel?: string;
    actionIcon?: ReactNode;
    onAction?: () => void;
}

/** Estado vacío de la consola (HU-25, AS2-148): siempre dice qué pasa y, si hay uno, el siguiente paso. */
export default function EmptyState({ message, actionLabel, actionIcon, onAction }: Readonly<Props>) {
    return (
        <div data-testid="empty-state">
            <Empty image={Empty.PRESENTED_IMAGE_SIMPLE} description={message}>
                {actionLabel && onAction && (
                    <Button type="primary" icon={actionIcon} onClick={onAction}>
                        {actionLabel}
                    </Button>
                )}
            </Empty>
        </div>
    );
}

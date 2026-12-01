import { useEffect } from "react";
import { create } from "zustand";
import { dashboardApi, type SystemStatus } from "../service/dashboardApi";

export const STATUS_REFRESH_MS = 30_000;

interface State {
    data: SystemStatus | null;
    error: string | null;
    loading: boolean;
    checkedAt: number;
    refresh: (force?: boolean) => Promise<void>;
}

export const useSystemStatusStore = create<State>((set, get) => ({
    data: null,
    error: null,
    loading: false,
    checkedAt: 0,
    refresh: async (force = false) => {
        const { loading, checkedAt } = get();
        if (loading || (!force && Date.now() - checkedAt < STATUS_REFRESH_MS - 500)) return;
        set({ loading: true });
        const result = await dashboardApi.systemStatus();
        set({ data: result.ok ? result.data : null, error: result.ok ? null : result.error.message,
            loading: false, checkedAt: Date.now() });
    },
}));

export function useSystemStatus() {
    const state = useSystemStatusStore();
    const { refresh } = state;
    useEffect(() => {
        void refresh();
        const timer = globalThis.setInterval(() => void refresh(), STATUS_REFRESH_MS);
        return () => globalThis.clearInterval(timer);
    }, [refresh]);
    return state;
}

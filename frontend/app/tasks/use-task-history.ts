import { useCallback, useEffect, useRef, useState } from "react";
import { request } from "../api";
import type { Task } from "./task";

type Snapshot = { endpoint: string; authorization: string } &
  ({ tasks: Task[]; error?: never } | { tasks?: never; error: string });

export function useTaskHistory(endpoint: string, authorization: string, taskId: string | undefined) {
  const [snapshot, setSnapshot] = useState<Snapshot>();
  const refreshCurrent = useRef<() => Promise<void>>(async () => {});

  useEffect(() => {
    if (!endpoint || !authorization) return;
    const controller = new AbortController();
    let started = 0;
    let applied = 0;
    let hasLoaded = false;

    async function refresh() {
      const sequence = ++started;
      try {
        const init = { signal: controller.signal };
        const tasks = taskId ? [await request<Task>(endpoint, authorization, init)]
          : await request<Task[]>(endpoint, authorization, init);
        if (!controller.signal.aborted && sequence > applied) {
          applied = sequence;
          hasLoaded = true;
          setSnapshot({ endpoint, authorization, tasks });
        }
      } catch (failure) {
        if (controller.signal.aborted) return;
        if (!hasLoaded && sequence > applied) {
          applied = sequence;
          setSnapshot({ endpoint, authorization, error: failure instanceof Error ? failure.message : "Could not load tasks." });
        }
        throw failure;
      }
    }

    refreshCurrent.current = refresh;
    void refresh().catch(() => {});
    const timer = window.setInterval(() => void refresh().catch(() => {}), 5000);
    return () => {
      controller.abort();
      window.clearInterval(timer);
      refreshCurrent.current = async () => {};
    };
  }, [endpoint, authorization, taskId]);

  const refresh = useCallback(() => refreshCurrent.current(), []);
  const current = snapshot?.endpoint === endpoint && snapshot.authorization === authorization ? snapshot : undefined;
  return { tasks: current?.tasks ?? [], loading: Boolean(endpoint && authorization && !current), error: current?.error, refresh };
}

export type TaskEvent = { sequence: number; status: string; occurred_at: string };

export async function readTaskEvents(
  path: string,
  authorization: string,
  cursor: number,
  signal: AbortSignal,
  onEvent: (event: TaskEvent) => void,
) {
  const response = await fetch(path, {
    cache: "no-store",
    headers: {
      Authorization: authorization,
      "X-AgentControl": "1",
      "Last-Event-ID": String(cursor),
      Accept: "text/event-stream",
    },
    signal,
  });
  if (!response.ok || !response.body) throw new Error("Task event stream unavailable.");

  const reader = response.body.getReader();
  const decoder = new TextDecoder();
  let buffer = "";
  try {
    for (;;) {
      const { value, done } = await reader.read();
      if (done) return;
      buffer += decoder.decode(value, { stream: true });
      let boundary = buffer.indexOf("\n\n");
      while (boundary !== -1) {
        const frame = buffer.slice(0, boundary);
        buffer = buffer.slice(boundary + 2);
        const data = frame.split("\n").find((line) => line.startsWith("data: "));
        if (data) onEvent(JSON.parse(data.slice(6)) as TaskEvent);
        boundary = buffer.indexOf("\n\n");
      }
    }
  } finally {
    await reader.cancel().catch(() => {});
    reader.releaseLock();
  }
}

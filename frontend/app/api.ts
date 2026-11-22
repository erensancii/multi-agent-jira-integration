export async function request<T>(path: string, authorization: string, init: RequestInit = {}): Promise<T> {
  const response = await fetch(path, {
    ...init,
    cache: "no-store",
    headers: {
      Authorization: authorization,
      "X-AgentControl": "1",
      "Content-Type": "application/json",
    },
  });
  if (!response.ok) {
    const failure = await response.json().catch(() => null);
    throw new Error(failure?.detail ?? (response.status === 401
      ? "Invalid credentials."
      : "Request failed (" + response.status + ")."));
  }
  if (response.status === 204) return undefined as T;
  return response.json();
}

type Props = {
  query: string;
  busy: boolean;
  onApply: (query: string) => void;
};

export function TaskFilters({ query, busy, onApply }: Props) {
  const filters = new URLSearchParams(query);
  return (
    <form onSubmit={(event) => {
      event.preventDefault();
      const params = new URLSearchParams();
      for (const [name, value] of new FormData(event.currentTarget)) {
        const filter = String(value).trim();
        if (filter) params.set(name, filter);
      }
      const query = params.size ? "?" + params : "";
      onApply(query);
    }}>
      <label>Jira key or title <input name="search" maxLength={255} defaultValue={filters.get("search") ?? ""} /></label>
      <label>Status <select name="status" defaultValue={filters.get("status") ?? ""}>
        <option value="">All statuses</option>
        {["QUEUED", "ASSIGNED", "COMPLETED", "BLOCKED", "FAILED", "CANCELLED"].map((status) =>
          <option key={status}>{status}</option>)}
      </select></label>
      <label>Mode <select name="mode" defaultValue={filters.get("mode") ?? ""}>
        <option value="">All modes</option>
        <option value="JIRA">Jira</option>
        <option value="MOCK">Mock</option>
      </select></label>
      <button disabled={busy}>Apply filters</button>
    </form>
  );
}

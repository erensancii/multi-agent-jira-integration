export const workspaceViews = {
  dashboard: "Dashboard",
  tasks: "Task history",
  organizations: "Organizations",
  agents: "Agents",
  repositories: "Repositories",
  policies: "Policies",
  jira: "Jira settings",
  standards: "Engineering standards",
  members: "Organization members",
  audit: "Audit log",
} as const;

export type WorkspaceView = keyof typeof workspaceViews;

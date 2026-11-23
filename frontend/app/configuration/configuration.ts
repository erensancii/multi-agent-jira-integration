export const agentRoles = { DEVELOPER: "Developer", QA: "QA", CODE_REVIEW: "Code review", SECURITY: "Security" } as const;
export type AgentRole = keyof typeof agentRoles;
export type Configuration = { id: string; name: string; value: string; max_active_tasks?: number; agent_active?: boolean; agent_role?: AgentRole };

export const configurationSections = ["agents", "repositories", "policies"] as const;
export type ConfigurationSection = typeof configurationSections[number];

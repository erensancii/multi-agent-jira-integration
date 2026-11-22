import type { ReactNode } from "react";
import "./styles.css";

export const metadata = {
  title: "AgentControl",
  description: "Agent orchestration and governance",
};

export default function RootLayout({ children }: { children: ReactNode }) {
  return <html lang="en"><body>{children}</body></html>;
}

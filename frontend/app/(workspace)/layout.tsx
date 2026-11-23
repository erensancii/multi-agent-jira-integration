import { Suspense, type ReactNode } from "react";
import WorkspaceShell from "../workspace-shell";

export default function WorkspaceLayout({ children }: { children: ReactNode }) {
  return <><Suspense fallback={<p role="status">Loading workspace...</p>}><WorkspaceShell /></Suspense>{children}</>;
}

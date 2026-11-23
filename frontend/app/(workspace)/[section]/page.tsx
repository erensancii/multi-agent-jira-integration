export const dynamicParams = false;

export function generateStaticParams() {
  return Object.keys(workspaceViews).map(section => ({ section }));
}

export default function WorkspaceSection() {
  return null;
}
import { workspaceViews } from "../../workspace-navigation";


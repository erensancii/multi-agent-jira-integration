import { notFound } from "next/navigation";

export default async function TaskDetailRoute({ params }: { params: Promise<{ taskId: string }> }) {
  const { taskId } = await params;
  if (!/^[a-f0-9]{8}(?:-[a-f0-9]{4}){3}-[a-f0-9]{12}$/i.test(taskId)) notFound();
  return null;
}

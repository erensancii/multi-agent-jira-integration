"use client";

import { useEffect, useState } from "react";

const storageKey = "agentcontrol-theme";

export function ThemeSwitch() {
  const [theme, setTheme] = useState<"dark" | "light">("dark");

  useEffect(() => {
    let saved = document.documentElement.dataset.theme;
    try {
      saved ??= localStorage.getItem(storageKey) ?? undefined;
    } catch {
      // Theme selection remains available for the current session.
    }
    if (saved === "light") {
      document.documentElement.dataset.theme = "light";
      setTheme("light");
    }
  }, []);

  function toggle() {
    const next = theme === "dark" ? "light" : "dark";
    document.documentElement.dataset.theme = next;
    setTheme(next);
    try {
      localStorage.setItem(storageKey, next);
    } catch {
      // Storage may be unavailable in restrictive browser contexts.
    }
  }

  return <button type="button" onClick={toggle}>Use {theme === "dark" ? "light" : "dark"} theme</button>;
}

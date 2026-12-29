/** What the browser keeps for the next visit. It may refuse to: a choice then stays until the page reloads. */
export function readKept(key: string): string | null {
  try {
    return localStorage.getItem(key)
  }
  catch {
    return null
  }
}

/** @param value null to forget it */
export function keep(key: string, value: string | null): void {
  try {
    if (value === null)
      localStorage.removeItem(key)
    else
      localStorage.setItem(key, value)
  }
  catch {
    // It stays in the page
  }
}

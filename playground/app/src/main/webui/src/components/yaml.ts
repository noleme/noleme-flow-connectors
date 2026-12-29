/** The line where a step starts, from 1, or 0 if it isn't found: the steps are what is indented the least under `steps:`. */
export function lineOf(yaml: string, step: string): number {
  const lines = yaml.split('\n')
  const start = lines.findIndex(line => /^steps\s*:/.test(line))
  if (start < 0)
    return 0
  const keys = lines.flatMap((line, index) => {
    const found = index > start && /^(\s*)(["']?)([^\s#"'][^:"']*?)\2\s*:(?:\s|$)/.exec(line)
    return found ? [{ line: index + 1, indent: found[1]!.length, key: found[3]! }] : []
  })
  const end = keys.findIndex(({ indent }) => indent === 0)
  const inside = end < 0 ? keys : keys.slice(0, end)
  return inside.find(({ indent, key }) => indent === inside[0]!.indent && key === step)?.line ?? 0
}

/** What to replace to go from a text to another: the cursor and the scroll stay where nothing changes. */
export function changeBetween(before: string, after: string): { from: number; to: number; insert: string } {
  const most = Math.min(before.length, after.length)
  let start = 0, end = 0
  while (start < most && before[start] === after[start])
    start++
  while (end < most - start && before[before.length - 1 - end] === after[after.length - 1 - end])
    end++
  return { from: start, to: before.length - end, insert: after.slice(start, after.length - end) }
}

/** A line of one text or of both. `far` stands for lines that didn't change. */
export interface DiffLine { kind: 'same' | 'added' | 'removed' | 'far'; text: string }

const AROUND = 3

/** What changed from a text to another, by line, with a few of the others around. */
export function diffOf(before: string, after: string): DiffLine[] {
  const all = compared(before.split('\n'), after.split('\n'))
  const isNear = all.map(() => false)
  all.forEach(({ kind }, index) => {
    if (kind !== 'same')
      isNear.fill(true, Math.max(0, index - AROUND), index + AROUND + 1)
  })
  return all.flatMap((line, index): DiffLine[] => {
    if (isNear[index])
      return [line]
    if (index > 0 && !isNear[index - 1])
      return []
    const next = isNear.indexOf(true, index), count = (next < 0 ? all.length : next) - index
    return [{ kind: 'far', text: `${count} unchanged ${count === 1 ? 'line' : 'lines'}` }]
  })
}

/** The longest list of lines that both have, in the same order, and the others. */
function compared(a: string[], b: string[]): DiffLine[] {
  const width = b.length + 1, longest = new Uint32Array((a.length + 1) * width)
  for (let i = a.length - 1; i >= 0; i--) {
    for (let j = b.length - 1; j >= 0; j--)
      longest[i * width + j] = a[i] === b[j] ? longest[(i + 1) * width + j + 1]! + 1 : Math.max(longest[(i + 1) * width + j]!, longest[i * width + j + 1]!)
  }
  const lines: DiffLine[] = []
  let i = 0, j = 0
  while (i < a.length || j < b.length) {
    if (i < a.length && j < b.length && a[i] === b[j]) {
      lines.push({ kind: 'same', text: a[i++]! })
      j++
    }
    else if (j === b.length || (i < a.length && longest[(i + 1) * width + j]! >= longest[i * width + j + 1]!))
      lines.push({ kind: 'removed', text: a[i++]! })
    else
      lines.push({ kind: 'added', text: b[j++]! })
  }
  return lines
}

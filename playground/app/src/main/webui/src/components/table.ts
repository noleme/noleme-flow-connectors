import { isRecord } from '@/services/tools/isRecord'

type Cell = string | number
export interface Table { columns: string[]; rows: Cell[][] }

/** Null unless it's a list of objects. An object inside gives a column for each of its fields, such as `order.amount`. */
export function tableOf(value: unknown): Table | null {
  if (!Array.isArray(value) || !value.length || !value.every(isRecord))
    return null
  const rows = value.map(row => new Map(cells(row, '')))
  const columns = [...new Set(rows.flatMap(row => [...row.keys()]))]
  return { columns, rows: rows.map(row => columns.map(column => row.get(column) ?? '')) }
}

/** Several tables, such as those that a sample saw one after the other. Null if one of the values can't be one. */
export const tablesOf = (value: unknown): unknown[] | null =>
  Array.isArray(value) && value.some(tableOf) && value.every(one => tableOf(one) || Array.isArray(one) && !one.length) ? value : null

function cells(row: Record<string, unknown>, before: string): [string, Cell][] {
  return Object.entries(row).flatMap(([key, value]): [string, Cell][] => {
    if (isRecord(value) && Object.keys(value).length)
      return cells(value, `${before}${key}.`)
    if (value === null || value === undefined)
      return [[before + key, '']]
    return [[before + key, typeof value === 'string' || typeof value === 'number' ? value : JSON.stringify(value)]]
  })
}

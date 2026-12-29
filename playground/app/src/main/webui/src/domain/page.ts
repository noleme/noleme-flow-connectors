/** Some of the items of a list, which has `total` of them. */
export interface Page<T> {
  items: T[]
  total: number
}

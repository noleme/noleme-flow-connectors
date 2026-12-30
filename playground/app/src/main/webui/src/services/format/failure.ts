const CLASS = String.raw`(?:[\w$]+\.)+[A-Z][\w$]*`
/* How the server joins an exception to its cause, in Outcome.told. Someone's own sentence can have these words too */
const CAUSE = new RegExp(`, because of (?=${CLASS}(?::|, because of |$))`)
const THROWN = new RegExp(`^(${CLASS})(?:: ?|$)`)
/* One that only wraps another has the name of that one as its message */
const WRAPPED = new RegExp(`^(${CLASS}(?:Exception|Error))(?:: ?|$)`)
/* The JVM always words it like this */
const CAST = new RegExp(String.raw`^class (${CLASS}) cannot be cast to class (${CLASS})(?: \(.*\))?$`)
/* Where a JSON parser was */
const PLACE = /\n at \[.*/g
const LONGEST = 300

const shortOf = (name: string) => name.slice(name.lastIndexOf('.') + 1).replaceAll('$', '.')

function partOf(text: string) {
  let name = '', said = text
  for (let found = THROWN.exec(said); found; found = WRAPPED.exec(said)) {
    name = shortOf(found[1]!)
    said = said.slice(found[0].length)
  }
  return { name, said: said.replace(PLACE, '').trim() }
}

function tell({ name, said }: { name: string; said: string }): string {
  const [given, wanted] = CAST.exec(said)?.slice(1).map(shortOf) ?? []
  /* A class can have the name of another, or be loaded twice */
  if (given !== wanted)
    return `expected ${wanted}, got ${given}`
  const words = said.length > LONGEST ? `${said.slice(0, LONGEST)}…` : said
  /* A path or a single word, such as that of a missing file, says nothing without the name */
  return /^[^/].*\s/.test(words) ? words : [name, words].filter(Boolean).join(': ')
}

/**
 * What a run tells of an exception, without what only a developer reads. It knows the shape of the text, and no type of exception:
 * what isn't of that shape stays as it is.
 */
export function readable(message: string): string {
  const told = message.split(CAUSE)
  if (!THROWN.test(told[0]!))
    return message
  const parts = told.map(partOf)
  return parts.filter(({ name, said }, index) => said || name !== parts[index + 1]?.name).map(tell)
    .reduce((all, next) => `${all}${/[.!?:]$/.test(all) ? '' : ':'} ${next}`)
}

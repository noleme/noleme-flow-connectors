import MarkdownIt from 'markdown-it'

/** No HTML, and no image: its address would be asked for as soon as someone looks. */
export const markdown = new MarkdownIt({ html: false, breaks: true }).disable('image')

/** For what makes sure of when the images are loaded, and from where. */
export const markdownWithImages = new MarkdownIt({ html: false, breaks: true })

/* What is elsewhere never takes the place of the page, nor of what is being typed there */
markdown.renderer.rules.link_open = (tokens, at, options, _, renderer) => {
  if (!String(tokens[at]!.attrGet('href')).startsWith('/')) {
    tokens[at]!.attrSet('target', '_blank')
    tokens[at]!.attrSet('rel', 'noopener noreferrer')
  }
  return renderer.renderToken(tokens, at, options)
}

import { vi } from 'vitest'

/* jsdom has the element, and not its methods */
HTMLDialogElement.prototype.showModal = vi.fn()
/* What is measured on the screen, where nothing is drawn */
Range.prototype.getClientRects = () => [] as never

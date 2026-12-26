/**
 * jsdom has no modal dialogs: just enough of `HTMLDialogElement` for the components that open one
 * (the `open` attribute and the `close` event), the rest of the page left as it is.
 */
export function polyfillDialog() {
  const proto = HTMLDialogElement.prototype
  if (typeof proto.showModal !== 'function') {
    proto.showModal = function (this: HTMLDialogElement) {
      this.setAttribute('open', '')
    }
  }
  if (typeof proto.close !== 'function') {
    proto.close = function (this: HTMLDialogElement) {
      if (this.hasAttribute('open')) {
        this.removeAttribute('open')
        this.dispatchEvent(new Event('close'))
      }
    }
  }
}

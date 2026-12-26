<script setup lang="ts">
import { computed, ref, watch } from 'vue'
import { useImageLoading } from '@/composables/useImageLoading'
import type { ViewedImage } from '@/reading/images'

/**
 * An image in full screen, as large as the window allows, never cropped nor distorted. A layer of
 * the page (native modal dialog), not the browser's full screen, which needs a gesture of the
 * player: the creator will also open it for everyone (US-10b). Closed with its button, Échap or a
 * click outside the image.
 *
 * Controlled: shown while `image` is set. Who opens it, and for whom, is the parent's business
 * (US-10: a player for himself only). On closing, the focus goes back to `returnFocus`, or else to
 * the element that had it at the opening.
 */
const props = defineProps<{
  image: ViewedImage | null
  /** Where the focus goes back on closing: the image clicked in the text. */
  returnFocus?: HTMLElement | null
}>()

const emit = defineEmits<{ close: [] }>()

const dialog = ref<HTMLDialogElement | null>(null)
let restoreTo: HTMLElement | null = null

const { attempt, failed, onError } = useImageLoading(() => props.image?.src ?? '')

const size = computed(() =>
  props.image
    ? { '--image-width': String(props.image.width), '--image-height': String(props.image.height) }
    : undefined,
)

watch(
  () => [props.image !== null, dialog.value] as const,
  ([open, element]) => {
    if (!element) {
      return
    }
    if (open && !element.open) {
      const active = document.activeElement
      restoreTo = props.returnFocus ?? (active instanceof HTMLElement ? active : null)
      element.showModal()
      // The layer itself rather than its close button: Espace or Entrée pressed out of habit, to
      // move the reading, change nothing. The button stays one Tab away.
      element.focus()
    } else if (!open) {
      if (element.open) {
        element.close()
      }
      // Without scrolling: the current line, which may have moved meanwhile, stays on screen.
      restoreTo?.focus({ preventScroll: true })
      restoreTo = null
    }
  },
  // After the rendering, once the dialog exists: opened right after mounting if given an image.
  { immediate: true, flush: 'post' },
)

/** A click outside the image reaches the dialog itself, which covers the whole window. */
function clicked(event: MouseEvent) {
  if (event.target === dialog.value) {
    emit('close')
  }
}

/** Closed by the browser itself (back gesture on Android…): the parent is told. */
function closed() {
  if (props.image) {
    emit('close')
  }
}
</script>

<template>
  <dialog
    ref="dialog"
    class="viewer"
    tabindex="-1"
    :aria-label="props.image ? `${props.image.alt}, en plein écran` : undefined"
    data-test="image-viewer"
    @click="clicked"
    @close="closed"
    @keydown.esc.prevent="emit('close')"
  >
    <template v-if="props.image">
      <p v-if="failed" class="error" data-test="viewer-error">
        Cette image n'a pas pu être chargée.
      </p>
      <img
        v-else
        :key="attempt"
        class="picture"
        :style="size"
        :src="props.image.src"
        :alt="props.image.alt"
        data-test="viewer-image"
        @error="onError"
      />
    </template>
    <button
      type="button"
      class="close"
      aria-label="Fermer le plein écran"
      title="Fermer (Échap)"
      data-test="viewer-close"
      @click="emit('close')"
    >
      ✕
    </button>
  </dialog>
</template>

<style scoped>
.viewer {
  position: fixed;
  inset: 0;
  width: 100%;
  max-width: none;
  height: 100%;
  max-height: none;
  margin: 0;
  /* Room for the close button above the image, and the same below to keep it centred. */
  padding: 3rem 0.75rem;
  color: var(--color-text);
  background: #000;
  border: none;
  overflow: hidden;
  cursor: zoom-out;
  /* The image is sized from the room left inside (cqw, cqh). */
  container-type: size;
}

/* Focused at the opening so that keys do nothing: the whole screen needs no outline. */
.viewer:focus {
  outline: none;
}

/* Only once open: a display on the dialog itself would show it closed. */
.viewer[open] {
  display: flex;
  align-items: center;
  justify-content: center;
}

.viewer::backdrop {
  background: rgb(0 0 0 / 0.6);
}

.picture {
  display: block;
  /* As large as possible, the ratio kept: limited by the width or by the height of the window. */
  width: min(100cqw, 100cqh * var(--image-width) / var(--image-height));
  height: auto;
  aspect-ratio: var(--image-width) / var(--image-height);
  object-fit: contain;
  cursor: default;
}

.error {
  cursor: default;
}

.close {
  position: absolute;
  top: 0.55rem;
  right: 0.75rem;
  padding: 0.3rem 0.6rem;
  font: inherit;
  font-size: 1.1rem;
  line-height: 1.2;
  color: var(--color-heading);
  background: rgb(0 0 0 / 0.5);
  border: 1px solid var(--color-border-hover);
  border-radius: 6px;
  cursor: pointer;
}

.close:hover {
  border-color: var(--color-text-muted);
}
</style>

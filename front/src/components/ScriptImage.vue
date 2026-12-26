<script setup lang="ts">
import { computed } from 'vue'
import { useImageLoading } from '@/composables/useImageLoading'

/**
 * An image of the story at its place in the text (US-10), the same for every player: centred and
 * without caption (docs/convention-pdf.md, section 5), shown as it is, reduced to the width of the
 * text if larger, never enlarged. Its place is reserved from its known size, so that its loading
 * does not move the text. A click, or Entrée / Espace once focused, asks to show it in full screen.
 * An image that cannot be loaded leaves a message in its place.
 */
const props = defineProps<{
  src: string
  alt: string
  /** Size in pixels. */
  width: number
  height: number
}>()

const emit = defineEmits<{ open: [trigger: HTMLElement] }>()

const { attempt, failed, onError } = useImageLoading(() => props.src)

/** Reserves the place of the image before it loads. */
const size = computed(() => ({
  '--image-width': `${props.width}px`,
  '--image-ratio': `${props.width} / ${props.height}`,
}))

function open(event: MouseEvent) {
  emit('open', event.currentTarget as HTMLElement)
}
</script>

<template>
  <figure class="story-image" :class="{ failed }" :style="size" data-test="image">
    <p v-if="failed" class="error" data-test="image-error">Cette image n'a pas pu être chargée.</p>
    <button
      v-else
      type="button"
      class="open"
      :aria-label="`${props.alt} : afficher en plein écran`"
      title="Afficher en plein écran"
      data-test="image-open"
      @click="open"
    >
      <img
        :key="attempt"
        :src="props.src"
        :alt="props.alt"
        :width="props.width"
        :height="props.height"
        loading="lazy"
        decoding="async"
        data-test="image-picture"
        @error="onError"
      />
    </button>
  </figure>
</template>

<style scoped>
.story-image {
  align-self: center;
  width: min(100%, var(--image-width));
  aspect-ratio: var(--image-ratio);
  margin: 0;
}

.open {
  display: block;
  width: 100%;
  height: 100%;
  padding: 0;
  background: none;
  border: none;
  cursor: zoom-in;
}

.open img {
  display: block;
  width: 100%;
  height: 100%;
  /* Never cropped nor distorted, even if the file disagrees with the size of the content. */
  object-fit: contain;
}

/* Wide enough for the message, even in the place of a small image. */
.story-image.failed {
  display: flex;
  align-items: center;
  justify-content: center;
  width: min(100%, max(var(--image-width), 18rem));
  min-height: 4.5rem;
  padding: 1rem;
  border: 1px dashed var(--color-border-hover);
  border-radius: var(--radius);
}

.error {
  color: var(--color-text-muted);
}
</style>

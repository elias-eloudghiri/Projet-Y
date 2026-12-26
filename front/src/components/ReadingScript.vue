<script setup lang="ts">
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { roomsApi, type RoomState } from '@/api/rooms'
import type { StoryBlock, StoryImage, StoryLine } from '@/api/stories'
import { imageAlt, imageNumbers, type ViewedImage } from '@/reading/images'
import ScriptImage from '@/components/ScriptImage.vue'

/**
 * Text of the story as every player reads it. Only the name of each character is coloured, in the
 * colour of the player who reads it, derived from the current attribution: a move recolours every
 * name at once. Replies keep the normal text colour.
 *
 * The current line (`state.position`, US-09) is highlighted and brought on screen for everyone; at
 * the end of the story, the end mark is. The creator may click a line to move the reading there.
 *
 * Images (US-10) stand at their place, the same for everyone; any player may ask to see one in full
 * screen, for himself only: the parent shows it.
 */
const props = defineProps<{
  /** Code of the room, for the address of the images. */
  code: string
  blocks: StoryBlock[]
  state: RoomState
  /** The creator: a click on a line moves the reading there. */
  selectable?: boolean
}>()

const emit = defineEmits<{
  select: [position: number]
  /** A player asks to see an image in full screen; `trigger` gets the focus back on closing. */
  openImage: [image: ViewedImage, trigger: HTMLElement]
}>()

const root = ref<HTMLElement | null>(null)
const finished = computed(
  () => props.blocks.length > 0 && props.state.position >= props.blocks.length,
)

/** Centres the current line, or the end mark, without animation if the player asked for less. */
async function showCurrent() {
  await nextTick()
  const target = root.value?.querySelector<HTMLElement>('[aria-current="step"]')
  const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)').matches ?? false
  // Missing in jsdom.
  target?.scrollIntoView?.({ block: 'center', behavior: reduced ? 'auto' : 'smooth' })
}

watch(
  () => [props.state.position, props.blocks.length],
  () => showCurrent(),
)
onMounted(() => showCurrent())

function select(index: number) {
  // A click that ends a text selection is not a command.
  if (!props.selectable || index === props.state.position || window.getSelection()?.toString()) {
    return
  }
  emit('select', index)
}

interface Speaker {
  id: string
  name: string
  /** Undefined while the character has no player (transient state): normal text colour. */
  color: string | undefined
}

/** Character id → name and colour (character → player → colour). */
const cast = computed(() => {
  const colors = new Map(props.state.players.map((p) => [p.id, p.color]))
  return new Map<string, Speaker>(
    props.state.characters.map((c) => [
      c.id,
      { id: c.id, name: c.name, color: colors.get(c.playerId) },
    ]),
  )
})

/** Speakers of a line, characters unknown to the room left out. */
function speakers(line: StoryLine): Speaker[] {
  return line.characterIds.flatMap((id) => cast.value.get(id) ?? [])
}

const numbers = computed(() => imageNumbers(props.blocks))
const imageCount = computed(() => numbers.value.filter((n) => n > 0).length)

/** The image of a block, with its address and its text alternative. */
function image(block: StoryImage, index: number): ViewedImage {
  const number = numbers.value[index] ?? 0
  return {
    src: roomsApi.imageUrl(props.code, number),
    alt: imageAlt(number, imageCount.value),
    width: block.width,
    height: block.height,
  }
}

/** « Alice », « Alice et Yann », « Alice, Yann et Rouge ». */
function separator(index: number, count: number): string {
  return index === count - 1 ? ' et ' : ', '
}
</script>

<template>
  <div ref="root" class="script">
    <p v-if="props.blocks.length === 0" class="empty" data-test="script-empty">
      Le texte de cette histoire n'est pas disponible : son PDF a été importé avant l'analyse des
      histoires.
    </p>
    <template v-for="(block, index) in props.blocks" :key="index">
      <p v-if="block.type === 'transition'" class="transition" data-test="transition">
        {{ block.text }}
      </p>
      <ScriptImage
        v-else-if="block.type === 'image'"
        v-bind="image(block, index)"
        @open="(trigger) => emit('openImage', image(block, index), trigger)"
      />
      <div
        v-else-if="block.type === 'line'"
        class="line"
        :class="{ current: index === props.state.position, selectable: props.selectable }"
        :aria-current="index === props.state.position ? 'step' : undefined"
        :title="
          props.selectable && index !== props.state.position
            ? 'Cliquer pour aller à cette réplique'
            : undefined
        "
        data-test="line"
        @click="select(index)"
      >
        <p class="speakers">
          <span v-if="block.label" class="name" data-test="speaker">{{ block.label }}</span>
          <template v-else>
            <template v-for="(speaker, i) in speakers(block)" :key="speaker.id">
              <span v-if="i > 0">{{ separator(i, speakers(block).length) }}</span>
              <span
                class="name"
                :style="speaker.color ? { '--name-color': speaker.color } : undefined"
                data-test="speaker"
                >{{ speaker.name }}</span
              >
            </template>
          </template>
          <span v-if="block.note" class="note" data-test="note"> ({{ block.note }})</span>
        </p>
        <p v-for="(paragraph, p) in block.paragraphs" :key="p" class="text" data-test="text">
          {{ paragraph }}
        </p>
      </div>
    </template>
    <p v-if="finished" class="the-end" aria-current="step" data-test="the-end">Fin</p>
  </div>
</template>

<style scoped>
.script {
  display: flex;
  flex-direction: column;
  gap: 1.25rem;
  text-align: center;
}

.empty {
  color: var(--color-text-muted);
}

.transition {
  color: var(--color-text-muted);
  font-style: italic;
  text-align: left;
}

.line {
  padding: 0.6rem 1rem;
  border: 1px solid transparent;
  border-radius: var(--radius);
  transition:
    background-color 0.2s,
    border-color 0.2s;
  /* Room for the sticky indicator and controls when the line is brought on screen. */
  scroll-margin: 6rem 0;
}

.line.selectable:not(.current) {
  cursor: pointer;
}

.line.selectable:not(.current):hover {
  background: var(--color-surface-raised);
}

.line.current {
  background: color-mix(in srgb, var(--color-accent) 14%, transparent);
  border-color: var(--color-accent);
}

.the-end {
  padding: 1rem;
  font-size: 1.3rem;
  font-weight: 700;
  letter-spacing: 0.1em;
  text-transform: uppercase;
  color: var(--color-heading);
  border: 1px solid var(--color-accent);
  border-radius: var(--radius);
  scroll-margin: 6rem 0;
}

@media (prefers-reduced-motion: reduce) {
  .line {
    transition: none;
  }
}

.speakers {
  margin-bottom: 0.25rem;
  overflow-wrap: anywhere;
}

.name {
  font-weight: 700;
  color: var(--name-color, var(--color-text));
}

.note {
  color: var(--color-text);
}

.text {
  color: var(--color-text);
  font-size: 1.1rem;
  line-height: 1.6;
  overflow-wrap: anywhere;
}

.text + .text {
  margin-top: 0.35rem;
}
</style>

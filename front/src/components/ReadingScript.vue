<script setup lang="ts">
import { computed } from 'vue'
import type { RoomState } from '@/api/rooms'
import type { StoryBlock, StoryLine } from '@/api/stories'

/**
 * Text of the story as every player reads it. Only the name of each character is coloured, in the
 * colour of the player who reads it, derived from the current attribution: a move recolours every
 * name at once. Replies keep the normal text colour.
 */
const props = defineProps<{
  blocks: StoryBlock[]
  state: RoomState
}>()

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

/** « Alice », « Alice et Yann », « Alice, Yann et Rouge ». */
function separator(index: number, count: number): string {
  return index === count - 1 ? ' et ' : ', '
}
</script>

<template>
  <div class="script">
    <p v-if="props.blocks.length === 0" class="empty" data-test="script-empty">
      Le texte de cette histoire n'est pas disponible : son PDF a été importé avant l'analyse des
      histoires.
    </p>
    <template v-for="(block, index) in props.blocks" :key="index">
      <p v-if="block.type === 'transition'" class="transition" data-test="transition">
        {{ block.text }}
      </p>
      <!-- Images are displayed by US-10. -->
      <div v-else-if="block.type === 'line'" class="line" data-test="line">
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

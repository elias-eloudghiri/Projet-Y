<script setup lang="ts">
import type { BoardPlayer } from '@/api/rooms'
import PlayerName from '@/components/PlayerName.vue'

/**
 * Who reads now (US-09), the same for every player: the colour and the pseudo of each reader,
 * never the name of the character (a hidden identity « ??? (Spade) » stays hidden). Several
 * readers for « X et Y » or a chorus, « Tout le monde » when every player reads.
 */
const props = defineProps<{
  readers: BoardPlayer[]
  /** Every player of the room reads. */
  everyone: boolean
  /** The reading reached the end of the story. */
  finished: boolean
}>()
</script>

<template>
  <div class="indicator" role="status" aria-live="polite" data-test="reader-indicator">
    <p v-if="props.finished" class="end" data-test="reader-end">Fin de l'histoire</p>
    <p v-else-if="props.readers.length === 0" class="idle" data-test="reader-none">
      Personne ne lit pour l'instant
    </p>
    <template v-else>
      <span class="label">{{ props.everyone ? 'Tout le monde lit' : 'Au tour de' }}</span>
      <ul class="readers" aria-label="Lecteurs en cours">
        <li v-for="reader in props.readers" :key="reader.id" data-test="reader">
          <PlayerName :pseudo="reader.pseudo" :color="reader.color" />
        </li>
      </ul>
    </template>
  </div>
</template>

<style scoped>
.indicator {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.35rem 0.85rem;
  min-height: 3rem;
  padding: 0.6rem 1rem;
  background: var(--color-surface-raised);
  border: 1px solid var(--color-border);
  border-radius: var(--radius);
  box-shadow: 0 6px 18px rgb(0 0 0 / 0.35);
}

.label {
  color: var(--color-text-muted);
  font-size: 0.85rem;
  text-transform: uppercase;
  letter-spacing: 0.06em;
}

.readers {
  display: flex;
  flex-wrap: wrap;
  gap: 0.35rem 1rem;
  min-width: 0;
  margin: 0;
  padding: 0;
  list-style: none;
  font-size: 1.05rem;
}

.readers li {
  min-width: 0;
  max-width: 100%;
}

.end {
  font-weight: 700;
  color: var(--color-heading);
}

.idle {
  color: var(--color-text-muted);
}
</style>

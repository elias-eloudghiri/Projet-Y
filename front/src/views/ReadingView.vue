<script setup lang="ts">
import { computed, onMounted, onUnmounted, ref, shallowRef } from 'vue'
import { RouterLink, useRoute, useRouter } from 'vue-router'
import { roomsApi, type Room } from '@/api/rooms'
import type { StoryBlock } from '@/api/stories'
import { ApiError } from '@/api/http'
import { useRoomState } from '@/composables/useRoomState'
import type { ViewedImage } from '@/reading/images'
import { isEveryone, isLine, readersOf } from '@/reading/readers'
import AssignmentPanel from '@/components/AssignmentPanel.vue'
import ImageViewer from '@/components/ImageViewer.vue'
import PlayerName from '@/components/PlayerName.vue'
import ReaderIndicator from '@/components/ReaderIndicator.vue'
import ReadingControls from '@/components/ReadingControls.vue'
import ReadingScript from '@/components/ReadingScript.vue'

/**
 * Reading page, reached by every player when the creator starts the reading: the cast, then the
 * text of the story, each character's name in the colour of its player (US-08). The attribution
 * panel opens over the page: the creator changes the attribution without leaving the reading
 * (US-07), and every name is recoloured at once.
 *
 * US-09: the indicator at the top shows who reads the current line, the same for everyone; the
 * creator moves the reading with the controls at the bottom, the keyboard or a click on a line.
 *
 * US-10: every player may show an image in full screen, for himself only (nothing is sent). While it
 * is open, the creator's reading shortcuts do nothing: a key meant for the image never moves the
 * reading by surprise.
 */
const route = useRoute()
const router = useRouter()
const code = String(route.params.code).toUpperCase()
const live = useRoomState(code)
const { meId, state, isCreator, moveError, readingBusy, readingError } = live

const room = ref<Room | null>(null)
const error = ref<string | null>(null)
const panelOpen = ref(false)
/** Image shown in full screen for this player only, and the image of the text that opened it. */
const viewed = shallowRef<{ image: ViewedImage; trigger: HTMLElement } | null>(null)
/** Content of the story, analysed from its PDF at import (docs/convention-pdf.md). */
const blocks = ref<StoryBlock[]>([])
let stopFollowing: (() => void) | null = null

/** Derived from the attribution as shown: a move changes the reader at once (US-07). */
const readers = computed(() =>
  state.value ? readersOf(blocks.value[state.value.position], state.value) : [],
)
const everyone = computed(() => (state.value ? isEveryone(readers.value, state.value) : false))
const hasText = computed(() => blocks.value.some(isLine))
const finished = computed(
  () => hasText.value && (state.value?.position ?? 0) >= blocks.value.length,
)

onMounted(async () => {
  try {
    const [loadedRoom, content] = await Promise.all([
      roomsApi.get(code),
      roomsApi.content(code),
      live.load(),
    ])
    room.value = loadedRoom
    blocks.value = content.blocks
  } catch (e) {
    error.value =
      e instanceof ApiError ? e.message : 'Impossible de charger la room. Réessaie plus tard.'
    return
  }
  if (state.value?.status === 'WAITING') {
    // Not started yet (link opened too early): back to the waiting room.
    await router.replace({ name: 'room', params: { code } })
    return
  }
  stopFollowing = live.follow()
})
onUnmounted(() => stopFollowing?.())
</script>

<template>
  <section class="card card-reading">
    <template v-if="error">
      <h1>Room introuvable</h1>
      <p class="alert alert-error" role="alert">{{ error }}</p>
      <RouterLink :to="{ name: 'home' }" class="back">Retour à l'accueil</RouterLink>
    </template>
    <p v-else-if="!room || !state" class="muted">Chargement…</p>
    <template v-else>
      <ReaderIndicator
        v-if="hasText"
        class="reader-bar"
        :readers="readers"
        :everyone="everyone"
        :finished="finished"
      />
      <div class="head">
        <div>
          <p class="eyebrow">Lecture en cours</p>
          <h1>{{ room.story.title }}</h1>
        </div>
        <button
          type="button"
          class="btn btn-secondary"
          aria-haspopup="dialog"
          data-test="open-assignment"
          @click="panelOpen = true"
        >
          {{ isCreator ? 'Modifier les personnages' : 'Voir les personnages' }}
        </button>
      </div>
      <ul class="cast" aria-label="Distribution">
        <li v-for="character in state.characters" :key="character.id" data-test="cast">
          <!-- Colour read from the attribution at display time, never stored. -->
          <span class="name" :style="{ color: live.characterColor(character.id) }">
            {{ character.name }}
          </span>
          <PlayerName
            v-if="live.playerOf(character.id)"
            :pseudo="live.playerOf(character.id)!.pseudo"
          />
        </li>
      </ul>
      <ReadingScript
        class="reading"
        :code="code"
        :blocks="blocks"
        :state="state"
        :selectable="isCreator && !readingBusy"
        @select="(position) => live.moveReading(position)"
        @open-image="(image, trigger) => (viewed = { image, trigger })"
      />
      <div v-if="isCreator && hasText" class="commands">
        <p v-if="readingError" class="alert alert-error" role="alert" data-test="reading-error">
          {{ readingError }}
        </p>
        <ReadingControls
          :blocks="blocks"
          :position="state.position"
          :busy="readingBusy"
          :keyboard="!panelOpen && !viewed"
          @move="(position) => live.moveReading(position)"
        />
      </div>
      <AssignmentPanel
        :open="panelOpen"
        :state="state"
        :me-id="meId"
        :editable="isCreator"
        :error="moveError"
        @close="panelOpen = false"
        @move="(characterId, playerId) => live.move(characterId, playerId)"
      />
      <ImageViewer
        :image="viewed?.image ?? null"
        :return-focus="viewed?.trigger"
        @close="viewed = null"
      />
    </template>
  </section>
</template>

<style scoped>
.card-reading {
  max-width: 1000px;
}

.muted {
  color: var(--color-text-muted);
}

/* Kept on screen while the text scrolls; the card has no overflow, sticky works. */
.reader-bar {
  position: sticky;
  top: 0.5rem;
  z-index: 2;
  margin-bottom: 1.25rem;
}

.commands {
  position: sticky;
  bottom: 0.5rem;
  z-index: 2;
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  margin-top: 2rem;
}

.back {
  display: inline-block;
  margin-top: 1rem;
}

.head {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  justify-content: space-between;
  gap: 0.75rem 1rem;
}

.eyebrow {
  color: var(--color-text-muted);
  font-size: 0.85rem;
  text-transform: uppercase;
  letter-spacing: 0.06em;
}

.card h1 {
  overflow-wrap: anywhere;
}

.cast {
  display: flex;
  flex-direction: column;
  gap: 0.5rem;
  margin: 1.25rem 0 0;
  padding: 0;
  list-style: none;
}

.cast li {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 0.3rem 0.75rem;
}

.reading {
  margin-top: 2rem;
  padding-top: 1.5rem;
  border-top: 1px solid var(--color-border);
}

.cast .name {
  font-weight: 700;
  overflow-wrap: anywhere;
}

@media (max-width: 640px) {
  .card-reading {
    padding: 1.25rem;
  }
}
</style>

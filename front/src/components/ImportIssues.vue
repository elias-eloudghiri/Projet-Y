<script setup lang="ts">
import type { ImportIssue } from '@/api/stories'

/** Errors and warnings of a story PDF, each with its page, text and rule. */
const props = defineProps<{
  errors?: ImportIssue[]
  warnings?: ImportIssue[]
}>()
</script>

<template>
  <div class="issues">
    <div
      v-if="props.errors?.length"
      class="alert alert-error"
      role="alert"
      data-test="import-errors"
    >
      <p class="title">
        {{
          props.errors.length === 1
            ? 'Le PDF ne peut pas être importé :'
            : `Le PDF ne peut pas être importé (${props.errors.length} erreurs) :`
        }}
      </p>
      <ul>
        <li v-for="(issue, index) in props.errors" :key="index" data-test="import-error">
          {{ issue.message }} <span class="rule">— {{ issue.rule }}</span>
        </li>
      </ul>
    </div>
    <div
      v-if="props.warnings?.length"
      class="alert alert-warning"
      role="status"
      data-test="import-warnings"
    >
      <p class="title">
        {{
          props.warnings.length === 1 ? 'Avertissement' : `${props.warnings.length} avertissements`
        }}
        (l'import reste possible) :
      </p>
      <ul>
        <li v-for="(issue, index) in props.warnings" :key="index" data-test="import-warning">
          {{ issue.message }}
        </li>
      </ul>
    </div>
  </div>
</template>

<style scoped>
.issues {
  display: flex;
  flex-direction: column;
  gap: 0.75rem;
}

.issues:empty {
  display: none;
}

.title {
  font-weight: 600;
}

ul {
  margin: 0.35rem 0 0;
  padding-left: 1.2rem;
}

li + li {
  margin-top: 0.2rem;
}

.rule {
  color: var(--color-text-muted);
  font-size: 0.85em;
}
</style>

<script setup lang="ts">
import { computed } from 'vue'
import { RouterView, useRoute } from 'vue-router'
import { SessionRecovery } from '@maragobus/shared'
import { hasRouteAccess } from '@maragobus/shared/auth/route-access'
import { useSessionStore } from '@maragobus/shared/auth/session'

const route = useRoute()
const session = useSessionStore()
const canRender = computed(() => route.matched.length > 0
  && (route.meta.requiresAuth === false
    || (session.ready && session.authenticated && hasRouteAccess(route.meta, session.user))))
</script>

<template>
  <SessionRecovery v-if="session.unavailable" />
  <RouterView v-else-if="canRender" />
</template>

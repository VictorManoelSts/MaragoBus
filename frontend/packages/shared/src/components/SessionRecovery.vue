<script setup lang="ts">
import { useRouter } from 'vue-router'
import { hasRouteAccess } from '../auth/route-access'
import { useSessionStore } from '../auth/session'
import BaseButton from './BaseButton.vue'
import BaseCard from './BaseCard.vue'

const session = useSessionStore()
const router = useRouter()

async function retry() {
  await session.restore()
  const route = router.currentRoute.value
  if (session.unavailable) return
  if ((route.meta.guestOnly && session.authenticated) || !hasRouteAccess(route.meta, session.user)) {
    await router.replace({ path: route.path, query: route.query, hash: route.hash, force: true })
  }
}

async function logout() {
  await session.logout()
  await router.replace('/login')
}
</script>

<template>
  <main class="mx-auto w-full max-w-lg px-4 py-8">
    <BaseCard>
      <p role="alert" class="text-content">{{ session.sessionMessage }}</p>
      <div class="mt-4 flex flex-wrap gap-3">
        <BaseButton :disabled="session.restoring" @click="retry">
          {{ session.restoring ? 'Restaurando sessão…' : 'Tentar novamente' }}
        </BaseButton>
        <BaseButton variant="outline" @click="logout">Sair</BaseButton>
      </div>
    </BaseCard>
  </main>
</template>

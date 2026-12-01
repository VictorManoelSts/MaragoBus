<script setup lang="ts">
import { useRouter } from 'vue-router'
import BaseButton from './BaseButton.vue'
import { useSessionStore } from '../auth/session'
import { mockAuthAvailable } from '../auth/service'
import { authNavigation } from '../auth/navigation'

const session = useSessionStore()
const router = useRouter()
async function logout() {
  await session.logout().catch(() => {})
  if (mockAuthAvailable) await authNavigation.afterLogout(router)
  else await router.replace('/login')
}
</script>

<template>
  <div v-if="session.authenticated" class="mt-5 space-y-3">
    <p v-if="session.user" class="text-helper text-muted">{{ mockAuthAvailable ? 'Sessão de teste: ' : '' }}{{ session.user.name }}</p>
    <BaseButton variant="outline" @click="logout">Sair</BaseButton>
  </div>
</template>

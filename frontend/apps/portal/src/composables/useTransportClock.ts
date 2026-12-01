import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useStudentDemoStore } from '../stores/student-demo'

export function useTransportClock(demonstration = true) {
  const demo = demonstration ? useStudentDemoStore() : undefined
  const wallClock = ref(new Date())
  const reference = computed(() => demo?.now(wallClock.value) ?? wallClock.value)
  let timer: ReturnType<typeof setTimeout> | undefined

  function refresh() {
    clearTimeout(timer)
    wallClock.value = new Date()
    if (document.visibilityState === 'visible') {
      timer = setTimeout(refresh, 60_000 - reference.value.getTime() % 60_000)
    }
  }

  onMounted(() => {
    document.addEventListener('visibilitychange', refresh)
    refresh()
  })
  if (demo) watch(() => demo.scenario, refresh)
  onUnmounted(() => {
    clearTimeout(timer)
    document.removeEventListener('visibilitychange', refresh)
  })

  return { reference, refresh }
}

import { createRouter, createWebHistory } from 'vue-router'
import type { RouteRecordRaw, RouterHistory } from 'vue-router'
import type { Pinia } from 'pinia'
import { realAuthAvailable } from '@maragobus/shared/auth/service'
import { createAccessGuard } from '@maragobus/shared/auth/route-access'
import { adminNavigationItems } from './admin-navigation'

const adminPages: Partial<Record<string, RouteRecordRaw['component']>> = {
  home: () => import('../pages/HomePage.vue'),
  colleges: () => import('../pages/CollegesPage.vue'),
  courses: () => import('../pages/CoursesPage.vue'),
}

declare module 'vue-router' {
  interface RouteMeta {
    adminTitle?: string
  }
}

const routes: RouteRecordRaw[] = [
  {
    path: '/',
    meta: { requiresAuth: true, allowedRoles: ['admin'] },
    component: () => import('../layouts/AdminShell.vue'),
    children: adminNavigationItems.map(item => {
      const page = adminPages[item.name] ?? (item.name === 'announcements' ? () => import('../pages/AnnouncementsPage.vue') : undefined)
      return {
        path: item.path.slice(1),
        name: item.name,
        meta: { adminTitle: item.title ?? item.label },
        component: page ?? (() => import('../pages/AdminPlaceholderPage.vue')),
        props: page ? false : { description: item.description, showLogout: item.name === 'profile' },
      }
    }),
  },
]
if (realAuthAvailable) {
  routes.unshift({
    path: '/login',
    name: 'admin-login',
    meta: { requiresAuth: false, guestOnly: true, adminTitle: 'Entrar' },
    component: () => import('../../../portal/src/pages/LoginPage.vue'),
    props: { application: 'admin' },
  })
}
if (import.meta.env.DEV) {
  routes.push({
    path: '/design-system',
    name: 'design-system',
    meta: { requiresAuth: false, adminTitle: 'Design System' },
    component: () => import('@maragobus/shared/demo'),
  })
}
routes.push({ path: '/:pathMatch(.*)*', redirect: { name: 'home' } })

export function createAdminRouter(history: RouterHistory = createWebHistory(import.meta.env.BASE_URL), pinia?: Pinia) {
  const router = createRouter({ history, routes })
  router.beforeEach(createAccessGuard('admin', pinia))
  router.afterEach((to, _from, failure) => {
    if (!failure && to.meta.adminTitle) document.title = `${to.meta.adminTitle} | MaragoBus Admin`
  })
  return router
}

export default createAdminRouter()



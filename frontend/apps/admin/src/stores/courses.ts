import { defineStore } from 'pinia'
import { inject, ref } from 'vue'
import type { InjectionKey } from 'vue'
import { createDemoCoursesService } from '../services/demo-courses'
import type { Course, CourseDetails, CoursesService } from '../services/courses'

export const coursesServiceKey: InjectionKey<CoursesService> = Symbol('coursesService')

export const useCoursesStore = defineStore('admin-courses', () => {
  const service = inject(coursesServiceKey, createDemoCoursesService, true)
  const courses = ref<Course[]>([])
  const listState = ref<'loading' | 'ready' | 'error'>('loading')

  async function load() {
    listState.value = 'loading'
    try {
      courses.value = await service.list()
      listState.value = 'ready'
    } catch {
      listState.value = 'error'
    }
  }

  function apply(course: Course) {
    const index = courses.value.findIndex(item => item.id === course.id)
    if (index === -1) courses.value.push(course)
    else courses.value[index] = course
  }

  async function save(details: CourseDetails, id?: string) {
    apply(await (id ? service.update(id, details) : service.create(details)))
  }

  async function setActive(id: string, active: boolean) {
    apply(await service.setActive(id, active))
  }

  return { courses, listState, load, save, setActive }
})

import { CourseValidationError } from './courses'
import type { Course, CourseDetails, CoursesService } from './courses'

const demoCourses: readonly Course[] = [
  { id: '64802d1d-c47e-473d-a221-7bfa3d58ce77', name: 'Administração', active: true },
  { id: 'f3828196-bdcb-46e9-bd1a-274c7097ce02', name: 'Engenharia Ambiental', active: true },
  { id: '93436ae3-5749-4023-b07d-7e463c129af1', name: 'História', active: false },
]

export function createDemoCoursesService(initial: readonly Course[] = demoCourses): CoursesService {
  const records = new Map(initial.map(course => [course.id, { ...course }]))

  function validateName(details: CourseDetails, id?: string) {
    const name = details.name.trim()
    if (!name) throw new CourseValidationError('Informe o nome do curso.')
    if (details.name.length > 150) {
      throw new CourseValidationError('Use até 150 caracteres no nome.')
    }
    if ([...records.values()].some(course => course.id !== id && course.name === name)) {
      throw new CourseValidationError('Já existe um curso com este nome.')
    }
    return name
  }

  function find(id: string) {
    const course = records.get(id)
    if (!course) throw new Error('Curso não encontrado.')
    return course
  }

  function save(course: Course) {
    records.set(course.id, course)
    return { ...course }
  }

  return {
    async list() {
      return [...records.values()].map(course => ({ ...course }))
    },
    async create(details) {
      return save({ name: validateName(details), id: crypto.randomUUID(), active: true })
    },
    async update(id, details) {
      return save({ ...find(id), name: validateName(details, id) })
    },
    async setActive(id, active) {
      return save({ ...find(id), active })
    },
  }
}

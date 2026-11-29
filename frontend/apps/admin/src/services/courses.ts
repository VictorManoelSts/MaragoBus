export interface CourseDetails {
  name: string
}

export interface Course extends CourseDetails {
  id: string
  active: boolean
}

export class CourseValidationError extends Error {}

export interface CoursesService {
  list(): Promise<Course[]>
  create(details: CourseDetails): Promise<Course>
  update(id: string, details: CourseDetails): Promise<Course>
  setActive(id: string, active: boolean): Promise<Course>
}

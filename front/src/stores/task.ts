import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { queryTasks, getTaskDetail, getTaskTimeline } from '@/api/task'
import type { TaskAdminListItem, TaskDetailResponse, TaskQueryRequest, TaskTimelineResponse } from '@/types/task'
import type { PageResponse } from '@/types/api'
import { useParkScopeStore } from '@/stores/parkScope'

export const useTaskStore = defineStore('task', () => {
  const parkScope = useParkScopeStore()
  const list = ref<TaskAdminListItem[]>([])
  const total = ref(0)
  const loading = ref(false)
  const detail = ref<TaskDetailResponse | null>(null)
  const detailLoading = ref(false)
  const timeline = ref<TaskTimelineResponse | null>(null)

  let listSequence = 0
  let detailSequence = 0
  watch(() => parkScope.scopeVersion, () => {
    listSequence++
    list.value = []
    total.value = 0
    loading.value = false
    detailSequence++
    detail.value = null
    detailLoading.value = false
    timeline.value = null
  }, { flush: 'sync' })

  async function fetchList(params: TaskQueryRequest) {
    const sequence = ++listSequence
    loading.value = true
    try {
      const res = await queryTasks(params)
      if (sequence !== listSequence) return
      const page = res.data as unknown as PageResponse<TaskAdminListItem>
      list.value = page.records
      total.value = page.total
    } catch (e) {
      console.error('Failed to fetch tasks', e)
    } finally {
      if (sequence === listSequence) loading.value = false
    }
  }

  async function fetchDetail(taskId: number) {
    const sequence = ++detailSequence
    detailLoading.value = true
    detail.value = null
    timeline.value = null
    try {
      const [detailRes, timelineRes] = await Promise.all([
        getTaskDetail(taskId, parkScope.selectedParkId),
        getTaskTimeline(taskId, parkScope.selectedParkId),
      ])
      if (sequence !== detailSequence) return
      detail.value = detailRes.data
      timeline.value = timelineRes.data
    } catch (e) {
      if (sequence !== detailSequence) return
      detail.value = null
      timeline.value = null
      console.error('Failed to fetch task detail', e)
    } finally {
      if (sequence === detailSequence) detailLoading.value = false
    }
  }

  return { list, total, loading, detail, detailLoading, timeline, fetchList, fetchDetail }
})

import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { queryVehicles, getVehicleDetail } from '@/api/vehicle'
import type { VehicleAdminListItem, VehicleDetailResponse, VehicleQueryRequest } from '@/types/vehicle'
import type { PageResponse } from '@/types/api'
import { useParkScopeStore } from '@/stores/parkScope'

export const useVehicleStore = defineStore('vehicle', () => {
  const parkScope = useParkScopeStore()
  const list = ref<VehicleAdminListItem[]>([])
  const total = ref(0)
  const loading = ref(false)
  const detail = ref<VehicleDetailResponse | null>(null)
  const detailLoading = ref(false)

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
  }, { flush: 'sync' })

  async function fetchList(params: VehicleQueryRequest) {
    const sequence = ++listSequence
    loading.value = true
    try {
      const res = await queryVehicles(params)
      if (sequence !== listSequence) return
      const page = res.data as unknown as PageResponse<VehicleAdminListItem>
      list.value = page.records
      total.value = page.total
    } catch (e) {
      console.error('Failed to fetch vehicles', e)
    } finally {
      if (sequence === listSequence) loading.value = false
    }
  }

  async function fetchDetail(vehicleId: number) {
    const sequence = ++detailSequence
    detailLoading.value = true
    detail.value = null
    try {
      const res = await getVehicleDetail(vehicleId, parkScope.selectedParkId)
      if (sequence !== detailSequence) return
      detail.value = res.data
    } catch (e) {
      if (sequence !== detailSequence) return
      detail.value = null
      console.error('Failed to fetch vehicle detail', e)
    } finally {
      if (sequence === detailSequence) detailLoading.value = false
    }
  }

  return { list, total, loading, detail, detailLoading, fetchList, fetchDetail }
})

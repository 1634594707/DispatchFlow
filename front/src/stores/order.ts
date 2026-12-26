import { defineStore } from 'pinia'
import { ref, watch } from 'vue'
import { queryOrders, getOrderDetail } from '@/api/order'
import type { OrderAdminListItem, OrderDetailResponse, OrderQueryRequest } from '@/types/order'
import type { PageResponse } from '@/types/api'
import { useParkScopeStore } from '@/stores/parkScope'

export const useOrderStore = defineStore('order', () => {
  const parkScope = useParkScopeStore()
  const list = ref<OrderAdminListItem[]>([])
  const total = ref(0)
  const loading = ref(false)
  const detail = ref<OrderDetailResponse | null>(null)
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

  async function fetchList(params: OrderQueryRequest) {
    const sequence = ++listSequence
    loading.value = true
    try {
      const res = await queryOrders(params)
      if (sequence !== listSequence) return
      const page = res.data as unknown as PageResponse<OrderAdminListItem>
      list.value = page.records
      total.value = page.total
    } catch (e) {
      console.error('Failed to fetch orders', e)
    } finally {
      if (sequence === listSequence) loading.value = false
    }
  }

  async function fetchDetail(orderId: number) {
    const sequence = ++detailSequence
    detailLoading.value = true
    detail.value = null
    try {
      const res = await getOrderDetail(orderId, parkScope.selectedParkId)
      if (sequence !== detailSequence) return
      detail.value = res.data
    } catch (e) {
      if (sequence !== detailSequence) return
      detail.value = null
      console.error('Failed to fetch order detail', e)
    } finally {
      if (sequence === detailSequence) detailLoading.value = false
    }
  }

  return { list, total, loading, detail, detailLoading, fetchList, fetchDetail }
})

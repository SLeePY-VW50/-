<script setup lang="ts">
import { onMounted, reactive, ref } from 'vue'
import http, { errorMessage } from '../../api/http'
import type { Lab, PeriodItem, PeriodSet } from '../../types'
import EmptyState from '../../components/EmptyState.vue'

const sets = ref<PeriodSet[]>([])
const labs = ref<Lab[]>([])
const selectedId = ref<number | null>(null)
const labId = ref<number | null>(null)
const assignSetId = ref<number | null>(null)
const error = ref('')
const success = ref('')
const saving = ref(false)
const form = reactive({ code: '', name: '', makeDefault: false, periods: [] as PeriodItem[] })
const sessions = ['MORNING', 'AFTERNOON', 'EVENING'] as const

function blankPeriod(periodNo: number): PeriodItem {
  return { periodNo, start: '08:30', end: '09:15', session: 'MORNING' }
}
function selectSet(id: number) {
  const current = sets.value.find((item) => item.periodSetId === id)
  if (!current) return
  selectedId.value = id
  form.code = current.code
  form.name = current.name
  form.makeDefault = false
  form.periods = current.periods.map((period) => ({ ...period }))
}
function addPeriod() {
  form.periods.push(blankPeriod(form.periods.length + 1))
}
function removePeriod(index: number) {
  form.periods.splice(index, 1)
  form.periods.forEach((period, position) => { period.periodNo = position + 1 })
}
async function load() {
  error.value = ''
  try {
    const [periodSets, labList] = await Promise.all([
      http.get<PeriodSet[]>('/api/admin/period-sets'),
      http.get<Lab[]>('/api/labs'),
    ])
    sets.value = periodSets
    labs.value = labList
    if (!labId.value && labList.length) labId.value = labList[0].labId
    if (!assignSetId.value && periodSets.length) assignSetId.value = periodSets[0].periodSetId
    if (selectedId.value) selectSet(selectedId.value)
    else if (periodSets.length) selectSet(periodSets[0].periodSetId)
  } catch (cause) { error.value = errorMessage(cause) }
}
function payload() {
  return {
    code: form.code.trim(),
    name: form.name.trim(),
    makeDefault: form.makeDefault,
    periods: form.periods.map((period, index) => ({
      periodNo: index + 1,
      start: period.start,
      end: period.end,
      session: period.session,
    })),
  }
}
async function save() {
  if (!form.code.trim() || !form.name.trim() || !form.periods.length) { error.value = '请填写方案编码、名称和至少一节'; return }
  saving.value = true; error.value = ''; success.value = ''
  try {
    const saved = selectedId.value
      ? await http.put<PeriodSet>(`/api/admin/period-sets/${selectedId.value}`, payload())
      : await http.post<PeriodSet>('/api/admin/period-sets', payload())
    success.value = `节次方案 ${saved.name} 已保存`
    selectedId.value = saved.periodSetId
    await load()
  } catch (cause) { error.value = errorMessage(cause) } finally { saving.value = false }
}
function createNew() {
  selectedId.value = null
  form.code = ''
  form.name = ''
  form.makeDefault = false
  form.periods = [blankPeriod(1)]
}
async function assign() {
  if (!labId.value || !assignSetId.value) return
  error.value = ''; success.value = ''
  try {
    await http.put(`/api/admin/period-sets/labs/${labId.value}`, { periodSetId: assignSetId.value })
    success.value = '实验室已改用所选节次方案'
  } catch (cause) { error.value = errorMessage(cause) }
}
onMounted(load)
</script>

<template>
  <div class="page">
    <header class="page-header"><div><span class="eyebrow">系统管理 · 节次</span><h1>节次方案</h1><p>维护 t_period_set。实验室未单独指定时使用默认方案。改方案不会改写已有预约。</p></div></header>
    <div v-if="success" class="success-banner" role="status">{{ success }}</div>
    <div v-if="error" class="error-banner" role="alert">{{ error }}</div>
    <section class="panel">
      <div class="panel__header"><h2>指定给实验室</h2></div>
      <form class="assign-form" @submit.prevent="assign">
        <label class="field"><span>实验室</span><select v-model.number="labId"><option v-for="lab in labs" :key="lab.labId" :value="lab.labId">{{ lab.name }}</option></select></label>
        <label class="field"><span>节次方案</span><select v-model.number="assignSetId"><option v-for="item in sets" :key="item.periodSetId" :value="item.periodSetId">{{ item.name }}</option></select></label>
        <button class="button button--primary" type="submit">指定</button>
      </form>
    </section>
    <section class="panel">
      <div class="panel__header"><h2>{{ selectedId ? '编辑方案' : '新建方案' }}</h2><button class="button" type="button" @click="createNew">新建</button></div>
      <label class="field"><span>已有方案</span><select :value="selectedId ?? ''" @change="selectSet(Number(($event.target as HTMLSelectElement).value))"><option v-for="item in sets" :key="item.periodSetId" :value="item.periodSetId">{{ item.code }} · {{ item.name }}</option></select></label>
      <form class="period-form" @submit.prevent="save">
        <label class="field"><span>编码</span><input v-model="form.code" maxlength="64"></label>
        <label class="field"><span>名称</span><input v-model="form.name" maxlength="128"></label>
        <label class="field confirm-row"><input v-model="form.makeDefault" type="checkbox">保存时设为默认方案</label>
        <EmptyState v-if="!form.periods.length" title="还没有节次" />
        <div v-for="(period, index) in form.periods" :key="index" class="period-row">
          <span class="mono">第 {{ index + 1 }} 节</span>
          <label class="field"><span>开始</span><input v-model="period.start" placeholder="08:30"></label>
          <label class="field"><span>结束</span><input v-model="period.end" placeholder="09:15"></label>
          <label class="field"><span>时段</span><select v-model="period.session"><option v-for="session in sessions" :key="session" :value="session">{{ session }}</option></select></label>
          <button class="button" type="button" @click="removePeriod(index)">删除</button>
        </div>
        <div class="period-actions"><button class="button" type="button" @click="addPeriod">加一节</button><button class="button button--primary" type="submit" :disabled="saving">{{ saving ? '保存中…' : '保存方案' }}</button></div>
      </form>
    </section>
  </div>
</template>

<style scoped>
.panel { margin-top: 20px; }.assign-form, .period-form { display: grid; gap: 12px; }.period-row, .assign-form { display: grid; grid-template-columns: 80px repeat(3, minmax(0, 160px)) auto; gap: 10px; align-items: end; }.assign-form { grid-template-columns: minmax(0, 240px) minmax(0, 280px) auto; }.confirm-row { display: flex; align-items: center; gap: 8px; }.period-actions { display: flex; gap: 10px; }
@media (max-width: 800px) { .period-row, .assign-form { grid-template-columns: 1fr; } }
</style>

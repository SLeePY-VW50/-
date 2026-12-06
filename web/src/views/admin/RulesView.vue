<script setup lang="ts">
import { computed, onMounted, reactive, ref } from 'vue'
import http, { errorMessage } from '../../api/http'
import type { CheckinCode, Lab, LabAvailability, LabRules, ResourceStatus, TimeRule } from '../../types'
import { statusLabels, today } from '../../utils'
import EmptyState from '../../components/EmptyState.vue'

const labs = ref<Lab[]>([])
const labId = ref<number | null>(null)
const rules = ref<LabRules | null>(null)
const editable = ref<TimeRule[]>([])
const seats = ref<LabAvailability['seats']>([])
const loading = ref(false)
const savingId = ref<number | null>(null)
const error = ref('')
const success = ref('')
const qr = ref<CheckinCode | null>(null)
const qrImage = ref('')
const weekdays = ['', '周一', '周二', '周三', '周四', '周五', '周六', '周日']
const statuses: ResourceStatus[] = ['ACTIVE', 'MAINTENANCE', 'DISABLED']
const missingDays = computed(() => {
  const present = new Set(editable.value.map((rule) => rule.dayOfWeek))
  return [1, 2, 3, 4, 5, 6, 7].filter((day) => !present.has(day))
})
const ruleForm = reactive({ dayOfWeek: 1, openStartPeriod: 1, openEndPeriod: 10, minPeriods: 1, maxPeriods: 5, advanceMinDays: 1, advanceMaxDays: 14 })
const seatForm = reactive({ seatCode: '', zoneCode: 'NORTH', seatIndex: 1, specLevel: 'STANDARD', nearWindow: false, seatId: null as number | null })

async function loadLabs() {
  try {
    labs.value = await http.get<Lab[]>('/api/labs')
    if (labs.value.length) { labId.value = labs.value[0].labId; await loadAll() }
  } catch (cause) { error.value = errorMessage(cause) }
}
async function loadAll() {
  await Promise.all([loadRules(), loadSeats()])
  qr.value = null
  qrImage.value = ''
}
async function loadRules() {
  if (!labId.value) return
  loading.value = true; error.value = ''
  try {
    rules.value = await http.get<LabRules>(`/api/labs/${labId.value}/rules`)
    editable.value = rules.value.weeklyRules.map((rule) => ({ ...rule })).sort((a, b) => a.dayOfWeek - b.dayOfWeek)
    if (missingDays.value.length) ruleForm.dayOfWeek = missingDays.value[0]
  } catch (cause) { error.value = errorMessage(cause); rules.value = null; editable.value = [] } finally { loading.value = false }
}
async function loadSeats() {
  if (!labId.value) return
  try {
    const availability = await http.get<LabAvailability>(`/api/labs/${labId.value}/availability`, { params: { date: today() } })
    seats.value = availability.seats
    seatForm.seatIndex = (availability.seats.at(-1)?.seatIndex ?? 0) + 1
  } catch (cause) { error.value = errorMessage(cause); seats.value = [] }
}
async function save(rule: TimeRule) {
  if (!labId.value) return
  savingId.value = rule.ruleId; error.value = ''; success.value = ''
  try {
    await http.put(`/api/admin/labs/${labId.value}/rules/${rule.ruleId}`, { openStartPeriod: Number(rule.openStartPeriod), openEndPeriod: Number(rule.openEndPeriod), minPeriods: Number(rule.minPeriods), maxPeriods: Number(rule.maxPeriods), advanceMinDays: Number(rule.advanceMinDays), advanceMaxDays: Number(rule.advanceMaxDays) })
    success.value = `${weekdays[rule.dayOfWeek]}开放规则已保存`
    await loadRules()
  } catch (cause) { error.value = errorMessage(cause) } finally { savingId.value = null }
}
async function createRule() {
  if (!labId.value) return
  error.value = ''; success.value = ''
  try {
    await http.post(`/api/admin/labs/${labId.value}/rules`, { ...ruleForm, dayOfWeek: Number(ruleForm.dayOfWeek), openStartPeriod: Number(ruleForm.openStartPeriod), openEndPeriod: Number(ruleForm.openEndPeriod), minPeriods: Number(ruleForm.minPeriods), maxPeriods: Number(ruleForm.maxPeriods), advanceMinDays: Number(ruleForm.advanceMinDays), advanceMaxDays: Number(ruleForm.advanceMaxDays) })
    success.value = `${weekdays[ruleForm.dayOfWeek]}开放规则已添加`
    await loadRules()
  } catch (cause) { error.value = errorMessage(cause) }
}
async function removeRule(rule: TimeRule) {
  if (!labId.value) return
  error.value = ''; success.value = ''
  try {
    await http.delete(`/api/admin/labs/${labId.value}/rules/${rule.ruleId}`)
    success.value = `${weekdays[rule.dayOfWeek]}开放规则已删除`
    await loadRules()
  } catch (cause) { error.value = errorMessage(cause) }
}
function editSeat(seat: LabAvailability['seats'][number]) {
  seatForm.seatId = seat.seatId
  seatForm.seatCode = seat.seatCode
  seatForm.zoneCode = seat.zoneCode
  seatForm.seatIndex = seat.seatIndex
  seatForm.specLevel = seat.specLevel
  seatForm.nearWindow = seat.nearWindow
}
function resetSeatForm() {
  seatForm.seatId = null
  seatForm.seatCode = ''
  seatForm.zoneCode = 'NORTH'
  seatForm.specLevel = 'STANDARD'
  seatForm.nearWindow = false
}
async function saveSeat() {
  if (!labId.value || !seatForm.seatCode.trim() || !seatForm.zoneCode.trim()) { error.value = '请填写工位编码和区域'; return }
  error.value = ''; success.value = ''
  const body = { seatCode: seatForm.seatCode.trim(), zoneCode: seatForm.zoneCode.trim(), seatIndex: Number(seatForm.seatIndex), specLevel: seatForm.specLevel, nearWindow: seatForm.nearWindow }
  try {
    if (seatForm.seatId) await http.put(`/api/admin/labs/${labId.value}/seats/${seatForm.seatId}`, body)
    else await http.post(`/api/admin/labs/${labId.value}/seats`, body)
    success.value = seatForm.seatId ? '工位已更新' : '工位已添加'
    resetSeatForm()
    await loadSeats()
  } catch (cause) { error.value = errorMessage(cause) }
}
async function removeSeat(seatId: number) {
  if (!labId.value) return
  error.value = ''; success.value = ''
  try {
    await http.delete(`/api/admin/labs/${labId.value}/seats/${seatId}`)
    success.value = '工位已删除'
    if (seatForm.seatId === seatId) resetSeatForm()
    await loadSeats()
  } catch (cause) { error.value = errorMessage(cause) }
}
async function updateSeatStatus(seatId: number, status: ResourceStatus) {
  error.value = ''; success.value = ''
  try { await http.patch(`/api/admin/seats/${seatId}/status`, { status }); success.value = '工位状态已更新'; await loadSeats() } catch (cause) { error.value = errorMessage(cause); await loadSeats() }
}
async function showQr() {
  if (!labId.value) return
  error.value = ''
  try {
    qr.value = await http.get<CheckinCode>(`/api/admin/resources/labs/${labId.value}/checkin-code`)
    const QRCode = (await import('qrcode')).default
    qrImage.value = await QRCode.toDataURL(qr.value.content, { margin: 1, width: 280 })
  } catch (cause) { error.value = errorMessage(cause); qr.value = null; qrImage.value = '' }
}
function downloadQr() {
  if (!qrImage.value || !labId.value) return
  const link = document.createElement('a')
  link.href = qrImage.value
  link.download = `lab-${labId.value}-checkin.png`
  link.click()
}
onMounted(loadLabs)
</script>

<template>
  <div class="page">
    <header class="page-header">
      <div><span class="eyebrow">实验室管理 · 开放与工位</span><h1>每周开放规则与工位</h1><p>按节次配置开放范围。新建实验室已带默认节次方案的一周规则，这里可以再改。学生扫码签到使用下方二维码。</p></div>
      <label class="field"><span>实验室</span><select v-model.number="labId" @change="loadAll"><option v-for="lab in labs" :key="lab.labId" :value="lab.labId">{{ lab.name }}</option></select></label>
    </header>
    <div v-if="success" class="success-banner" role="status">{{ success }}</div>
    <div v-if="error" class="error-banner" role="alert">{{ error }}</div>
    <div v-if="loading" class="loading-line">正在读取每周规则</div>
    <EmptyState v-else-if="!error && !editable.length" title="暂无开放规则" />
    <section v-else class="rule-list">
      <article v-for="rule in editable" :key="rule.ruleId" class="panel rule-row">
        <div class="rule-day"><strong>{{ weekdays[rule.dayOfWeek] || `星期${rule.dayOfWeek}` }}</strong><span class="mono">{{ rule.openTime }}–{{ rule.closeTime }}</span></div>
        <div class="rule-fields">
          <label class="field"><span>起始节</span><input v-model.number="rule.openStartPeriod" type="number" min="1"></label>
          <label class="field"><span>结束节</span><input v-model.number="rule.openEndPeriod" type="number" min="1"></label>
          <label class="field"><span>最少节</span><input v-model.number="rule.minPeriods" type="number" min="1"></label>
          <label class="field"><span>最多节</span><input v-model.number="rule.maxPeriods" type="number" min="1"></label>
          <label class="field"><span>最少提前/天</span><input v-model.number="rule.advanceMinDays" type="number" min="0"></label>
          <label class="field"><span>最多提前/天</span><input v-model.number="rule.advanceMaxDays" type="number" min="0"></label>
          <button class="button button--primary" :disabled="savingId === rule.ruleId" @click="save(rule)">{{ savingId === rule.ruleId ? '保存中…' : '保存' }}</button>
          <button class="button" type="button" @click="removeRule(rule)">删除</button>
        </div>
      </article>
    </section>
    <section v-if="missingDays.length" class="panel">
      <div class="panel__header"><h2>补一天开放规则</h2></div>
      <form class="admin-form" @submit.prevent="createRule">
        <label class="field"><span>星期</span><select v-model.number="ruleForm.dayOfWeek"><option v-for="day in missingDays" :key="day" :value="day">{{ weekdays[day] }}</option></select></label>
        <label class="field"><span>起始节</span><input v-model.number="ruleForm.openStartPeriod" type="number" min="1"></label>
        <label class="field"><span>结束节</span><input v-model.number="ruleForm.openEndPeriod" type="number" min="1"></label>
        <button class="button button--primary" type="submit">添加规则</button>
      </form>
    </section>
    <section v-if="rules" class="panel rule-notes"><h2>关联签到与取消规则</h2><dl class="detail-list"><dt>免费取消</dt><dd>开始前 {{ rules.cancellation.freeBeforeHours }} 小时</dd><dt>签到窗口</dt><dd>开始前 {{ rules.checkin.beforeMinutes }} 分钟，宽限 {{ rules.checkin.graceMinutes }} 分钟</dd><dt>选择有效期</dt><dd>{{ rules.checkin.choiceExpireSeconds }} 秒</dd><dt>失败锁定</dt><dd>失败 {{ rules.checkin.maxFailedAttempts }} 次后锁定 {{ rules.checkin.lockoutMinutes }} 分钟</dd></dl></section>
    <section class="panel">
      <div class="panel__header"><h2>工位</h2></div>
      <form class="admin-form" @submit.prevent="saveSeat">
        <label class="field"><span>工位编码</span><input v-model="seatForm.seatCode" maxlength="32"></label>
        <label class="field"><span>区域</span><input v-model="seatForm.zoneCode" maxlength="32"></label>
        <label class="field"><span>序号</span><input v-model.number="seatForm.seatIndex" type="number" min="1"></label>
        <label class="field"><span>配置</span><select v-model="seatForm.specLevel"><option>STANDARD</option><option>HIGH</option><option>GPU</option></select></label>
        <label class="field confirm-row"><input v-model="seatForm.nearWindow" type="checkbox">靠窗</label>
        <button class="button button--primary" type="submit">{{ seatForm.seatId ? '保存工位' : '添加工位' }}</button>
        <button v-if="seatForm.seatId" class="button" type="button" @click="resetSeatForm">取消编辑</button>
      </form>
      <EmptyState v-if="!seats.length" title="该实验室暂无工位" />
      <div v-else class="table-wrap"><table class="data-table"><thead><tr><th>工位</th><th>区域</th><th>序号</th><th>配置</th><th>靠窗</th><th>状态</th><th></th></tr></thead><tbody><tr v-for="seat in seats" :key="seat.seatId"><td class="mono">{{ seat.seatCode }}</td><td>{{ seat.zoneCode }}</td><td class="mono">{{ seat.seatIndex }}</td><td>{{ seat.specLevel }}</td><td>{{ seat.nearWindow ? '是' : '否' }}</td><td><select :value="seat.status" class="status-select" @change="updateSeatStatus(seat.seatId, ($event.target as HTMLSelectElement).value as ResourceStatus)"><option v-for="status in statuses" :key="status" :value="status">{{ statusLabels[status] }}</option></select></td><td><button class="button" type="button" @click="editSeat(seat)">编辑</button> <button class="button" type="button" @click="removeSeat(seat.seatId)">删除</button></td></tr></tbody></table></div>
    </section>
    <section class="panel">
      <div class="panel__header"><h2>签到二维码</h2><button class="button button--primary" type="button" @click="showQr">查看二维码</button></div>
      <p>学生用微信小程序扫描该实验室二维码签到。二维码内容只包含实验室编号和签名。</p>
      <div v-if="qrImage" class="qr-box"><img :src="qrImage" alt="实验室签到二维码" width="280" height="280"><p class="mono">{{ qr?.content }}</p><button class="button" type="button" @click="downloadQr">下载 PNG</button></div>
    </section>
  </div>
</template>

<style scoped>
.rule-list { display: grid; gap: 12px; }.rule-row { display: grid; grid-template-columns: 140px minmax(0, 1fr); align-items: end; margin-bottom: 0; padding: 17px 19px; box-shadow: none; }.rule-day strong, .rule-day span { display: block; }.rule-day strong { font-size: 17px; font-weight: 700; }.rule-day span { margin-top: 6px; color: var(--muted); font-size: 12px; }.rule-fields { display: grid; grid-template-columns: 1fr 1fr repeat(4, .8fr) auto auto; gap: 10px; align-items: end; }.rule-notes, .panel { margin-top: 20px; }.admin-form { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px; align-items: end; margin-bottom: 16px; }.confirm-row { display: flex; align-items: center; gap: 8px; }.status-select { min-height: 40px; padding: 8px 10px; }.qr-box { display: grid; justify-items: start; gap: 8px; }.qr-box .mono { max-width: 520px; word-break: break-all; }
@media (max-width: 1200px) { .rule-row, .admin-form { grid-template-columns: 1fr; } .rule-fields { grid-template-columns: repeat(3, 1fr); } }
</style>

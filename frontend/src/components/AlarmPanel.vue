<template>
  <div class="alarm-panel">
    <!-- 添加闹钟 -->
    <div class="alarm-add">
      <input
        v-model="newTime"
        type="time"
        class="alarm-time-input"
        aria-label="闹钟时间"
      />
      <input
        v-model="newLabel"
        type="text"
        class="alarm-label-input"
        placeholder="备注（如：起床）"
        maxlength="20"
        @keydown.enter="add"
      />
      <button class="alarm-add-btn" :disabled="!newTime" @click="add">添加</button>
    </div>

    <!-- 闹钟列表 -->
    <div class="alarm-list">
      <div v-if="alarms.length === 0" class="alarm-empty">
        还没有闹钟，添加一个吧 ⏰
      </div>
      <div
        v-for="a in sortedAlarms"
        :key="a.id"
        class="alarm-item"
        :class="{ disabled: !a.enabled }"
      >
        <div class="alarm-time">{{ a.time }}</div>
        <div class="alarm-label">{{ a.label }}</div>
        <div class="alarm-actions">
          <button
            class="alarm-toggle"
            :class="{ on: a.enabled }"
            :title="a.enabled ? '已开启' : '已关闭'"
            @click="toggleAlarm(a.id)"
          >
            {{ a.enabled ? 'ON' : 'OFF' }}
          </button>
          <button class="alarm-del" title="删除" @click="removeAlarm(a.id)">✕</button>
        </div>
      </div>
    </div>

    <div class="alarm-tip">提示：桌宠运行时才会响铃哦~</div>
  </div>
</template>

<script setup lang="ts">
import { ref, computed } from 'vue'
import { alarms, addAlarm, removeAlarm, toggleAlarm } from '../services/alarms'

const newTime = ref('')
const newLabel = ref('')

/** 按时间升序展示 */
const sortedAlarms = computed(() =>
  [...alarms.value].sort((a, b) => a.time.localeCompare(b.time)),
)

function add() {
  if (!newTime.value) return
  addAlarm(newTime.value, newLabel.value)
  newTime.value = ''
  newLabel.value = ''
}
</script>

<style scoped>
.alarm-panel {
  flex: 1;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}

/* ===== 添加区 ===== */
.alarm-add {
  display: flex;
  gap: 6px;
  padding: 10px 12px;
  border-bottom: 1px solid rgba(255, 255, 255, 0.08);
  background: rgba(168, 85, 247, 0.08);
}

.alarm-time-input {
  width: 92px;
  padding: 6px 8px;
  border: 1px solid rgba(255, 255, 255, 0.15);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.08);
  color: #fff;
  font-size: 14px;
  outline: none;
  color-scheme: dark;
  flex-shrink: 0;
}
.alarm-time-input:focus {
  border-color: #a855f7;
}

.alarm-label-input {
  flex: 1;
  min-width: 0;
  padding: 6px 10px;
  border: 1px solid rgba(255, 255, 255, 0.15);
  border-radius: 8px;
  background: rgba(255, 255, 255, 0.08);
  color: #fff;
  font-size: 13px;
  outline: none;
  user-select: text;
  -webkit-user-select: text;
  pointer-events: auto;
}
.alarm-label-input:focus {
  border-color: #a855f7;
}
.alarm-label-input::placeholder {
  color: rgba(255, 255, 255, 0.3);
}

.alarm-add-btn {
  padding: 6px 14px;
  border: none;
  border-radius: 8px;
  background: #7c3aed;
  color: #fff;
  font-size: 13px;
  cursor: pointer;
  flex-shrink: 0;
  transition: background 0.2s;
}
.alarm-add-btn:hover:not(:disabled) {
  background: #a855f7;
}
.alarm-add-btn:disabled {
  opacity: 0.4;
  cursor: not-allowed;
}

/* ===== 列表 ===== */
.alarm-list {
  flex: 1;
  overflow-y: auto;
  padding: 8px 12px;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.alarm-empty {
  text-align: center;
  padding: 40px 12px;
  color: rgba(255, 255, 255, 0.4);
  font-size: 13px;
}

.alarm-item {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 10px 12px;
  border-radius: 10px;
  background: rgba(255, 255, 255, 0.06);
  border: 1px solid rgba(255, 255, 255, 0.06);
  transition: opacity 0.2s;
}
.alarm-item.disabled {
  opacity: 0.45;
}

.alarm-time {
  font-family: 'Consolas', 'Courier New', monospace;
  font-size: 20px;
  font-weight: 700;
  color: #fff;
  letter-spacing: 1px;
  flex-shrink: 0;
  min-width: 64px;
}

.alarm-label {
  flex: 1;
  min-width: 0;
  font-size: 13px;
  color: rgba(255, 255, 255, 0.8);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  user-select: text;
  -webkit-user-select: text;
}

.alarm-actions {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-shrink: 0;
}

.alarm-toggle {
  padding: 4px 8px;
  border: 1px solid rgba(255, 255, 255, 0.15);
  border-radius: 6px;
  background: rgba(255, 255, 255, 0.06);
  color: rgba(255, 255, 255, 0.5);
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
  transition: all 0.2s;
}
.alarm-toggle.on {
  background: rgba(34, 197, 94, 0.2);
  border-color: rgba(34, 197, 94, 0.4);
  color: #86efac;
}

.alarm-del {
  padding: 4px 7px;
  border: none;
  border-radius: 6px;
  background: none;
  color: rgba(255, 255, 255, 0.4);
  font-size: 13px;
  cursor: pointer;
  transition: all 0.2s;
}
.alarm-del:hover {
  background: rgba(239, 68, 68, 0.2);
  color: #f87171;
}

.alarm-tip {
  padding: 8px 12px;
  border-top: 1px solid rgba(255, 255, 255, 0.06);
  font-size: 11px;
  color: rgba(255, 255, 255, 0.3);
  text-align: center;
  flex-shrink: 0;
}

/* 滚动条 */
.alarm-list::-webkit-scrollbar {
  width: 4px;
}
.alarm-list::-webkit-scrollbar-thumb {
  background: rgba(255, 255, 255, 0.15);
  border-radius: 2px;
}
</style>

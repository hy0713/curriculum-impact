<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'

const props = defineProps({ label: String, draft: [Object, Array, String], busy: Boolean })
const emit = defineEmits(['close'])
const dialog = ref(null)
const initial = JSON.stringify(props.draft)
const changed = computed(() => JSON.stringify(props.draft) !== initial)

function close() {
  if (props.busy || (changed.value && !window.confirm('有尚未保存的修改，确定放弃并关闭吗？'))) return false
  emit('close')
  return true
}
// Native dialogs make the page inert, but Tab can still leave for the browser toolbar.
function wrapTab(event) {
  const controls = [...dialog.value.querySelectorAll('button:enabled, input:enabled, select:enabled, textarea:enabled, a[href]')]
    .filter((el) => !el.closest('[inert]') && el.getClientRects().length)
  const first = controls[0], last = controls.at(-1)
  if (event.target !== (event.shiftKey ? first : last)) return
  event.preventDefault()
  const target = event.shiftKey ? last : first
  target.focus()
}
function beforeUnload(event) {
  if (!changed.value) return
  event.preventDefault()
  event.returnValue = true
}
onMounted(() => {
  dialog.value.showModal()
  window.addEventListener('beforeunload', beforeUnload)
})
onBeforeUnmount(() => {
  window.removeEventListener('beforeunload', beforeUnload)
  dialog.value.close()
})
</script>

<template>
  <dialog ref="dialog" class="modal" :aria-label="label" @cancel.prevent="close" @click.self="close" @keydown.tab="wrapTab">
    <div class="panel" :aria-busy="busy">
      <slot :close="close" />
    </div>
  </dialog>
</template>

<style scoped>
.modal { color:var(--ink); width:min(730px,94vw); max-width:94vw; max-height:92dvh; padding:0;
  border:0; border-radius:15px; box-shadow:0 20px 65px #0c25482b }
.modal::backdrop { background:#10254566 }
.panel { max-height:92dvh; overflow:auto; overscroll-behavior:contain; scroll-padding:20px 0 80px }
.panel :deep(.modal-actions) { position:sticky; bottom:-22px; background:white; padding:12px 0;
  margin-bottom:0; border-top:1px solid var(--line); z-index:2 }
@media(max-width:1150px){ .panel :deep(.modal-actions) { bottom:-16px } }
:global(body:has(dialog[open])) { overflow:hidden }
</style>

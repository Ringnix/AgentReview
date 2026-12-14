import { ref } from 'vue'
import { friendlyDetail } from './friendly-errors'

export const notice = ref(null)
export const confirmation = ref(null)
let timer

function show(text, kind) {
  clearTimeout(timer)
  notice.value = { text: kind === 'alert' ? friendlyDetail(text) : text, kind }
  timer = setTimeout(() => { notice.value = null }, 3200)
}

export const ElMessage = {
  success: text => show(text, 'status'),
  warning: text => show(text, 'alert'),
  error: text => show(text, 'alert'),
}

export const ElMessageBox = {
  confirm(message, title, options) {
    settleConfirmation(false)
    return new Promise((resolve, reject) => {
      confirmation.value = { message, title, options, resolve, reject }
    })
  },
}

export function settleConfirmation(confirmed) {
  const current = confirmation.value
  if (!current) return
  confirmation.value = null
  if (confirmed) current.resolve()
  else current.reject(new Error('Confirmation cancelled'))
}

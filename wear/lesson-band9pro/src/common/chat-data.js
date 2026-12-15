// Pure editor data is available before a page receives its app instance.
const MAX_QUESTION_LENGTH = 120
const MAX_QUESTION_BYTES = 360
const ACTIONS = ['EXPLAIN', 'DEFINITIONS', 'QUIZ', 'FLASHCARDS', 'SUMMARY', 'CONTINUE']

function fitsUtf8(value, limit) {
  if (typeof value !== 'string' || value.length > limit) return false
  try { return encodeURIComponent(value).replace(/%[\dA-F]{2}/g, '_').length <= limit } catch (_) { return false }
}

function validQuestionDraft(value) {
  return fitsUtf8(value, MAX_QUESTION_BYTES) && value.length <= MAX_QUESTION_LENGTH &&
    !/[\u0000-\u001f\u007f-\u009f\u2028\u2029]/.test(value)
}

function createChatState() {
  return { selection: null, threadId: null, pending: null, waiting: [], history: [], receipt: null, sharedReceipt: null, completed: [],
    phoneLanguage: null, reply: null, shared: null, status: '', ready: false }
}

module.exports = { ACTIONS, MAX_QUESTION_LENGTH, createChatState, fitsUtf8, validQuestionDraft }

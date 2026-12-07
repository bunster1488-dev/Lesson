const MAX_ITEMS = 5
const MAX_SHELF_CHARS = 20000
const MAX_BASE64 = 14400
const MAX_SIDE = 480
const CACHE_SLOTS = 8
const BASE64 = 'ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/'
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/

function jpegThumbnail(base64) {
  if (typeof base64 !== 'string' || base64.length < 8 || base64.length > MAX_BASE64 ||
      base64.length % 4 !== 0 || !/^[A-Za-z0-9+/]+={0,2}$/.test(base64)) return null
  const padding = base64.endsWith('==') ? 2 : base64.endsWith('=') ? 1 : 0
  const finalValue = BASE64.indexOf(base64[base64.length - padding - 1])
  if (padding === 2 && (finalValue & 15) !== 0 || padding === 1 && (finalValue & 3) !== 0) return null
  const bytes = new Uint8Array(base64.length / 4 * 3 - padding)
  for (let input = 0, output = 0; input < base64.length; input += 4) {
    const a = BASE64.indexOf(base64[input])
    const b = BASE64.indexOf(base64[input + 1])
    const c = Math.max(0, BASE64.indexOf(base64[input + 2]))
    const d = Math.max(0, BASE64.indexOf(base64[input + 3]))
    bytes[output++] = a << 2 | b >> 4
    if (output < bytes.length) bytes[output++] = b << 4 | c >> 2
    if (output < bytes.length) bytes[output++] = c << 6 | d
  }

  if (bytes[0] !== 0xff || bytes[1] !== 0xd8) return null
  let components = 0
  let hasQuantization = false
  let hasHuffman = false
  for (let offset = 2; offset < bytes.length;) {
    if (bytes[offset++] !== 0xff) return null
    while (bytes[offset] === 0xff) offset++
    const marker = bytes[offset++]
    if (offset + 2 >= bytes.length) return null
    const length = bytes[offset] * 256 + bytes[offset + 1]
    const end = offset + length
    if (length < 2 || end >= bytes.length) return null
    if (marker === 0xc0) {
      if (components !== 0 || length < 8 || bytes[offset + 2] !== 8) return null
      const height = bytes[offset + 3] * 256 + bytes[offset + 4]
      const width = bytes[offset + 5] * 256 + bytes[offset + 6]
      components = bytes[offset + 7]
      if (width < 1 || width > MAX_SIDE || height < 1 || height > MAX_SIDE ||
          components !== 1 && components !== 3 || length !== 8 + 3 * components) return null
    } else if (marker === 0xda) {
      if (!hasHuffman || !hasQuantization || components === 0 || length !== 6 + 2 * components ||
          bytes[offset + 2] !== components || bytes[end - 3] !== 0 || bytes[end - 2] !== 63 || bytes[end - 1] !== 0) return null
      for (let scan = end; scan < bytes.length; scan++) {
        if (bytes[scan] !== 0xff) continue
        while (bytes[scan + 1] === 0xff) scan++
        const code = bytes[++scan]
        if (code === 0xd9) return scan === bytes.length - 1 && scan > end + 1 ? bytes : null
        if (code !== 0 && (code < 0xd0 || code > 0xd7)) return null
      }
      return null
    } else if (marker === 0xdb) {
      if (length < 67) return null
      hasQuantization = true
    } else if (marker === 0xc4) {
      if (length < 19) return null
      hasHuffman = true
    } else if (marker !== 0xdd && marker !== 0xfe && (marker < 0xe0 || marker > 0xef)) {
      return null
    }
    offset = end
  }
  return null
}

function validStudy(items) {
  if (items === undefined) return true
  if (!Array.isArray(items) || items.length > MAX_ITEMS) return false
  const ids = new Set()
  for (const item of items) {
    if (!item || !Object.keys(item).every(key => ['id', 'title', 'text', 'image'].includes(key)) ||
        typeof item.id !== 'string' || !UUID.test(item.id) || ids.has(item.id) ||
        typeof item.title !== 'string' || item.title.length > 40 || !item.title.trim() ||
        typeof item.text !== 'string' || item.text.length > 400 || !item.text.trim() && item.image === undefined ||
        item.image !== undefined && !jpegThumbnail(item.image)) return false
    ids.add(item.id)
  }
  return JSON.stringify(items).length <= MAX_SHELF_CHARS
}

// The Base64 in the band snapshot is the offline source. A single active preview is materialized on demand.
function createStudyPhotoCache(file, name = 'lesson-study-photo') {
  let sequence = 0
  let slot = 0
  let uri = ''
  let busy = false
  let queued = null

  function erase(target, finish) {
    if (!target) { finish(true); return }
    try {
      file.delete({ uri: target, success: () => finish(true),
        fail: (detail, code) => finish(code === 301 || detail === 301) })
    } catch (_) { finish(false) }
  }

  function reserve(target, finish) {
    // readArrayBuffer distinguishes a missing file from an I/O error. A reused slot must be erased first.
    try {
      file.readArrayBuffer({ uri: target, length: 1, success: () => erase(target, finish),
        fail: (detail, code) => finish(code === 301 || detail === 301) })
    } catch (_) { finish(false) }
  }

  function pump() {
    if (busy || queued === null) return
    const request = queued
    queued = null
    busy = true
    const previous = uri
    uri = ''

    function complete(value) {
      busy = false
      if (request.sequence === sequence) {
        uri = value
        if (request.report) request.report(value)
      }
      pump()
    }

    erase(previous, () => {
      const bytes = request.image && jpegThumbnail(request.image)
      if (sequence !== request.sequence || !bytes) { complete(''); return }
      slot = (slot + 1) % CACHE_SLOTS
      const target = 'internal://cache/' + name + '-' + slot + '.jpg'
      reserve(target, available => {
        if (!available || sequence !== request.sequence) { complete(''); return }
        function failed() { erase(target, () => complete('')) }
        try {
          file.writeArrayBuffer({ uri: target, buffer: bytes, append: false,
            success() {
              if (sequence === request.sequence) complete(target)
              else failed()
            }, fail: failed })
        } catch (_) { failed() }
      })
    })
  }

  return {
    show(image, report) {
      queued = { sequence: ++sequence, image, report }
      pump()
    },
    clear() {
      queued = { sequence: ++sequence, image: null }
      pump()
    }
  }
}

module.exports = { MAX_SHELF_CHARS, createStudyPhotoCache, jpegThumbnail, validStudy }

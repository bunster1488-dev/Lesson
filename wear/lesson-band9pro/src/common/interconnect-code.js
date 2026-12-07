function readXmsCode(detail, code) {
  for (const candidate of [code, detail && typeof detail === 'object' ? detail.code : detail]) {
    const value = typeof candidate === 'string' && /^\d{1,7}$/.test(candidate)
      ? Number(candidate) : candidate
    if (Number.isInteger(value) && value >= 0 && value <= 9999999) return value
  }
  return undefined
}

module.exports = { readXmsCode }

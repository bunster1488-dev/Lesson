const { readFileSync } = require('node:fs')
const { join } = require('node:path')
const { createRequire } = require('node:module')
const vm = require('node:vm')

// A cold Vela launch gets a fresh app module graph. Do not share one Node
// require.cache snapshot between simulated devices or reset the app's cache.
function appModules(path) {
  const modules = new Map()
  function load(file) {
    if (modules.has(file)) return modules.get(file).exports
    const module = { exports: {} }
    modules.set(file, module)
    const local = createRequire(file)
    const body = readFileSync(file, 'utf8')
    const run = vm.runInThisContext('(function (module, require) {\n' + body + '\n})', { filename: file })
    run(module, id => load(local.resolve(id)))
    return module.exports
  }
  const local = createRequire(path)
  return id => load(local.resolve(id))
}

function wearApp(load) {
  const path = join(__dirname, '../src/app.ux')
  const script = readFileSync(path, 'utf8').split('<script>')[1].split('</script>')[0]
    .replace('export default', 'globalThis.definition =')
  const scope = { require: load || appModules(path) }
  vm.runInNewContext(script, scope, { filename: path })
  return { $def: scope.definition }
}

module.exports = { wearApp }

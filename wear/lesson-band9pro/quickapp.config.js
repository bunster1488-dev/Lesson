module.exports = {
  sourceRoot: 'src',
  output: 'dist',
  designWidth: 168,
  minPlatformVersion: 1200,
  postHook(config) {
    if (config.mode !== 'development') return
    const { rspack } = require('@rspack/core')
    config.optimization.minimizer = [
      new rspack.SwcJsMinimizerRspackPlugin({
        minimizerOptions: { module: true, minify: true, mangle: false, compress: false }
      })
    ]
  }
}

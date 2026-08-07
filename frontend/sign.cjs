// electron-builder 自定义签名钩子（无操作，CommonJS）。
// 本地打包没有代码签名证书，跳过 Windows 代码签名步骤，
// 直接产出未签名的 exe（首次运行可能被 SmartScreen 拦截，点“仍要运行”即可）。
module.exports = {
  default: async (configuration) => {
    // configuration.path 为待签名文件；此处不做任何签名
    return
  }
}

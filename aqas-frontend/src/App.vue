<template>
  <router-view />
</template>

<style>
* { margin: 0; padding: 0; box-sizing: border-box; }
body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; background: #f5f7fa; }
#app { min-height: 100vh; }

@media print {
  body { background: #fff !important; }
  .el-aside,
  .el-header,
  .no-print,
  .el-page-header__back,
  .el-page-header .el-divider--vertical {
    display: none !important;
  }
  .el-container,
  .el-main {
    display: block !important;
    padding: 0 !important;
    margin: 0 !important;
    background: #fff !important;
    overflow: visible !important;
    min-height: auto !important;
  }
  .el-card {
    box-shadow: none !important;
    border: 1px solid #dcdfe6 !important;
    break-inside: avoid;
  }
}
</style>

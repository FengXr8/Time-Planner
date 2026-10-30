<template>
  <el-card shadow="never">
    <el-result icon="info" :title="title" :sub-title="subTitle">
      <template #extra>
        <el-alert
          type="info"
          :closable="false"
          show-icon
          title="该模块后端接口尚未开发，当前页面为占位骨架"
          style="text-align: left"
        />
      </template>
    </el-result>

    <el-divider content-position="left">待实现功能点</el-divider>
    <ul style="margin: 0; padding-left: 20px; color: #606266; line-height: 2">
      <li v-for="p in points" :key="p">{{ p }}</li>
    </ul>
  </el-card>
</template>

<script setup>
defineProps({
  title: { type: String, required: true },
  subTitle: { type: String, default: '' },
  points: { type: Array, default: () => [] }
})
</script>

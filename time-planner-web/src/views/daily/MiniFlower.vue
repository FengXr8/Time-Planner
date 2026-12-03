<template>
  <span class="mini-flower" :class="state" aria-hidden="true">
    <svg v-if="state !== 'none'" viewBox="0 0 24 24">
      <g class="petals">
        <circle
          v-for="k in 5"
          :key="k"
          cx="12"
          cy="6.8"
          r="3.4"
          :transform="`rotate(${(k - 1) * 72} 12 12)`"
        />
      </g>
      <circle class="center" cx="12" cy="12" r="2" />
    </svg>
    <span v-else class="dot" />
  </span>
</template>

<script setup>
defineProps({
  /** done = 实心粉花 / partial = 浅色描边花 / none = 空圆 */
  state: { type: String, default: 'none' }
})
</script>

<style scoped>
.mini-flower {
  display: inline-grid;
  place-items: center;
  width: 22px;
  height: 22px;
}
.mini-flower svg {
  width: 100%;
  height: 100%;
  overflow: visible;
}
.mini-flower .petals circle {
  fill: var(--sg-coral);
}
.mini-flower .center {
  fill: var(--sg-tangerine);
}
.mini-flower.partial .petals circle {
  fill: none;
  stroke: rgba(243, 167, 163, 0.55);
  stroke-width: 1.4;
}
.mini-flower.partial .center {
  fill: none;
  stroke: rgba(246, 201, 140, 0.75);
  stroke-width: 1.2;
}
.mini-flower .dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  border: 1.5px solid rgba(91, 70, 54, 0.18);
  background: rgba(255, 255, 255, 0.5);
}
</style>

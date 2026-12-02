<script setup>
// 手绘描边图标：统一 24 网格、圆头笔触，按 name 取路径
defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 20 },
  strokeWidth: { type: [Number, String], default: 1.8 }
})

const ICONS = {
  home: 'M4 11.5 12 4.5l8 7M6 10.5v9h12v-9M10 19.5v-5h4v5',
  clock: 'M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17M12 7.5v5l3 2',
  list: 'm7 9 1.1 1.1 2-2.3M12.5 9.5h5m-10.6 4 1.1 1.1 2-2.3m3.5 1.2h5',
  calendar:
    'M6 5h12a1.5 1.5 0 0 1 1.5 1.5v12A1.5 1.5 0 0 1 18 20H6a1.5 1.5 0 0 1-1.5-1.5v-12A1.5 1.5 0 0 1 6 5M4.5 10h15M8 3.5v3M16 3.5v3M8.5 14h.01M12 14h.01M15.5 14h.01M8.5 17h.01M12 17h.01',
  notebook: 'M6.5 4H19v16H6.5A1.5 1.5 0 0 1 5 18.5v-13A1.5 1.5 0 0 1 6.5 4M8.5 4v16M12 9h4M12 13h4',
  chart: 'M4.5 4.5v15h15M8.5 15v-4M12.5 15V8m4 7v-6',
  gear: 'M12 8.5a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7M12 3.5V6m0 12v2.5M3.5 12H6m12 0h2.5M6 6l1.8 1.8m8.4 8.4L18 18M18 6l-1.8 1.8M7.8 16.2 6 18',
  user: 'M12 4a3.5 3.5 0 1 0 0 7a3.5 3.5 0 1 0 0-7M5 20c0-3.6 3.1-6 7-6s7 2.4 7 6',
  doc: 'M6.5 3.5h8l4 4V20a1 1 0 0 1-1 1h-11a1 1 0 0 1-1-1zM14.5 3.5v4h4M9 12h6M9 15.5h6',
  ticket: 'M6 6.5h12A1.5 1.5 0 0 1 19.5 8v8a1.5 1.5 0 0 1-1.5 1.5H6A1.5 1.5 0 0 1 4.5 16V8A1.5 1.5 0 0 1 6 6.5M14 7v2m0 2v2m0 2v2',
  book: 'M12 6.5c-1.6-1.3-3.9-1.9-7-1.9v13c3.1 0 5.4.6 7 1.9 1.6-1.3 3.9-1.9 7-1.9v-13c-3.1 0-5.4.6-7 1.9M12 6.5v13',
  search: 'M10.5 4a6.5 6.5 0 1 0 0 13a6.5 6.5 0 1 0 0-13m4.8 11.3 4.2 4.2',
  bell: 'M6 16.5V11a6 6 0 0 1 12 0v5.5M12 5V3.5M4.5 16.5h15M10 19.5a2 2 0 0 0 4 0',
  plus: 'M12 5v14M5 12h14',
  target: 'M12 3.5a8.5 8.5 0 1 0 0 17a8.5 8.5 0 1 0 0-17M12 7a5 5 0 1 0 0 10a5 5 0 1 0 0-10M12 11.5v.01',
  flame:
    'M12 3.5c1 3.2 4.5 4.8 4.5 9a4.5 4.5 0 0 1-9 0c0-2 1-3 1.6-4.2.6 1.2 1.5 1.7 1.5 1.7 0-2.3 1.2-4.3 1.4-6.5z',
  'chevron-down': 'm7 10 5 5 5-5',
  'chevron-right': 'm10 7 5 5-5 5',
  'arrow-right': 'M5 12h14m-6-6 6 6-6 6',
  logout: 'M10 4.5H6A1.5 1.5 0 0 0 4.5 6v12A1.5 1.5 0 0 0 6 19.5h4M14 8.5l3.5 3.5-3.5 3.5m3.5-3.5H9',
  check: 'm5.5 12.5 4 4 9-9',
  flower:
    'M12 12c-3-4-1-7.5 0-7.5s3 3.5 0 7.5c4-3 7.5-1 7.5 0s-3.5 3-7.5 0c3 4 1 7.5 0 7.5s-3-3.5 0-7.5c-4 3-7.5 1-7.5 0s3.5-3 7.5 0M12 12v.01',
  spark: 'M12 3.5l1.8 5.2 5.2 1.8-5.2 1.8-1.8 5.2-1.8-5.2-5.2-1.8 5.2-1.8z',
  leaf: 'M5 19c0-8 5-13 14-14-1 9-6 14-14 14zm0 0c3-4 6-7 10-10'
}
</script>

<template>
  <svg
    :width="size"
    :height="size"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    :stroke-width="strokeWidth"
    stroke-linecap="round"
    stroke-linejoin="round"
    aria-hidden="true"
  >
    <path :d="ICONS[name] || ''" />
  </svg>
</template>

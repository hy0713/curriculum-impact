<script setup>
defineProps({ name: String })
const icons = {
  overview: 'M3 3h7v7H3z M14 3h7v7h-7z M3 14h7v7H3z M14 14h7v7h-7z',
  revision: 'M12 4H4v16h16v-8 M10 14l1-4 8-8 3 3-8 8z',
  schedule: 'M3 5h18v16H3z M3 10h18 M7 3v4m10-4v4 M7 14h2m4 0h4M7 17h4',
  mapping: 'M3 7h17l-4-4 M21 17H4l4 4',
  changes: 'M9 3H4v18h5 M15 3h5v18h-5 M12 4v2m0 5v2m0 5v2',
  graph: 'M9 3h6v5H9z M12 8v4M5 16v-4h14v4 M2 16h6v5H2z M16 16h6v5h-6z',
  credits: 'M4 20V10h3v10z M11 20V4h3v16z M18 20V8h3v12z',
  data: 'M4 6c0-5 16-5 16 0s-16 5-16 0v12c0 5 16 5 16 0V6 M4 12c0 5 16 5 16 0',
  refresh: 'M20 10a8 8 0 1 0-1 7M20 4v6h-6',
  export: 'M12 3v12m-5-5 5 5 5-5 M4 16v5h16v-5',
  arrow: 'M4 12h15m-6-6 6 6-6 6',
  book: 'M12 6Q7 3 2 5v14q5-2 10 1 5-3 10-1V5q-5-2-10 1v14',
  alert: 'M12 3 2 20h20z M12 9v4m0 3v.1',
  check: 'M4 12l5 5L20 6',
}
</script>
<template>
  <svg
    aria-hidden="true"
    width="20"
    height="20"
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    stroke-width="1.75"
    stroke-linecap="round"
    stroke-linejoin="round"
  >
    <path :d="icons[name]" />
  </svg>
</template>

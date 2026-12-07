<template>
  <UserManualPage :manual="customFunctionsManual" />
</template>

<script setup>
import UserManualPage from '@/components/user-manual/UserManualPage.vue'
import customFunctionsManual from '@/data/user-manual/customFunctions'
</script>

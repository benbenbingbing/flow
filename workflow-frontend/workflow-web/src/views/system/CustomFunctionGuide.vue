<template>
  <UserManualPage :manual="customFunctionsManual" :show-header="false">
    <template #cell-example="{ row }">
      <el-button
        link
        type="primary"
        aria-haspopup="dialog"
        :aria-label="`${row.path}的代码示例`"
        @click="openExample(row)"
      >
        查看示例
      </el-button>
    </template>
  </UserManualPage>

  <el-dialog
    v-model="exampleVisible"
    :title="example?.title"
    width="min(900px, calc(100vw - 24px))"
    top="6vh"
    append-to-body
    destroy-on-close
  >
    <div v-if="selection && example" class="example-content">
      <p class="example-path">{{ selection.path }}</p>
      <el-tabs v-if="variants.length" v-model="activeExample">
        <el-tab-pane v-for="[key, label] in variants" :key="key" :name="key" :label="label">
          <CustomFunctionExampleContent
            v-if="key === activeExample"
            :example="examples[key]"
            :parameters="parameters[key]"
            :return-cases="returnCases[key]"
            :binding="selection.binding"
          />
        </el-tab-pane>
      </el-tabs>
      <CustomFunctionExampleContent
        v-else
        :key="selection.example"
        :example="example"
        :parameters="parameters[selection.example]"
        :return-cases="returnCases[selection.example]"
        :binding="selection.binding"
      />
    </div>
  </el-dialog>
</template>

<script setup>
import { computed, ref } from 'vue'
import UserManualPage from '@/components/user-manual/UserManualPage.vue'
import CustomFunctionExampleContent from '@/components/user-manual/CustomFunctionExampleContent.vue'
import customFunctionsManual, { customFunctionExampleVariants } from '@/data/user-manual/customFunctions'
import frontendExamples from '@/data/user-manual/custom-function-examples/frontend'
import backendExamples from '@/data/user-manual/custom-function-examples/backend'
import parameters from '@/data/user-manual/custom-function-examples/parameters'
import returnCases from '@/data/user-manual/custom-function-examples/returns'

const examples = { ...frontendExamples, ...backendExamples }
const selection = ref(null)
const exampleVisible = ref(false)
const activeExample = ref('')
const example = computed(() => examples[selection.value?.example])
const variants = computed(() => customFunctionExampleVariants[selection.value?.example] ?? [])

function openExample(row) {
  selection.value = row
  activeExample.value = row.example
  exampleVisible.value = true
}
</script>

<style scoped>
.example-content {
  max-height: 72vh;
  overflow-y: auto;
}

.example-path {
  margin: 0 0 12px;
  line-height: 1.65;
  overflow-wrap: anywhere;
  color: var(--el-text-color-secondary);
}
</style>

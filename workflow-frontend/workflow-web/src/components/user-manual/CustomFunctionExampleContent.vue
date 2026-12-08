<template>
  <el-tabs v-model="activeTab">
    <el-tab-pane label="代码示例" name="code">
      <p class="example-text">{{ example.summary }}</p>
      <table class="example-parameters" aria-label="示例参数">
        <thead>
          <tr><th scope="col">参数</th><th scope="col">来源与用法</th><th scope="col">示例值</th></tr>
        </thead>
        <tbody>
          <tr v-for="[name, source, value] in parameters" :key="name">
            <th scope="row"><code>{{ name }}</code></th>
            <td>{{ source }}</td>
            <td><code>{{ value }}</code></td>
          </tr>
        </tbody>
      </table>
      <div v-for="snippet in example.snippets" :key="snippet.label" class="example-snippet">
        <div class="example-snippet__header">
          <span>{{ snippet.label }}</span>
          <el-button link type="primary" :aria-label="`复制 ${snippet.label}`" @click="copySnippet(snippet.code)">
            复制
          </el-button>
        </div>
        <pre><code>{{ snippet.code }}</code></pre>
      </div>
    </el-tab-pane>
    <el-tab-pane label="返回结构" name="returns" lazy>
      <section
        v-for="result in returnCases"
        :key="result.title || example.title"
        :aria-label="result.title"
        class="example-return-case"
      >
        <h4 v-if="result.title">{{ result.title }}</h4>
        <p class="example-text">{{ result.summary }}</p>
        <table v-if="result.fields.length" class="example-parameters" aria-label="返回字段">
          <thead>
            <tr><th scope="col">字段</th><th scope="col">类型</th><th scope="col">含义</th></tr>
          </thead>
          <tbody>
            <tr v-for="[field, type, description] in result.fields" :key="field">
              <th scope="row"><code>{{ field }}</code></th>
              <td><code>{{ type }}</code></td>
              <td>{{ description }}</td>
            </tr>
          </tbody>
        </table>
        <div v-for="snippet in result.snippets" :key="snippet.label" class="example-snippet">
          <div class="example-snippet__header">
            <span>{{ snippet.label }}</span>
            <el-button link type="primary" :aria-label="`复制 ${snippet.label}`" @click="copySnippet(snippet.code)">
              复制
            </el-button>
          </div>
          <pre><code>{{ snippet.code }}</code></pre>
        </div>
        <p v-if="result.emptyNote" class="example-text">{{ result.emptyNote }}</p>
      </section>
    </el-tab-pane>
    <el-tab-pane label="配置方法" name="setup">
      <ol class="example-steps">
        <li v-for="step in example.steps" :key="step">{{ step }}</li>
        <li v-if="binding">{{ binding }}</li>
      </ol>
      <p v-if="example.note" class="example-text">{{ example.note }}</p>
    </el-tab-pane>
  </el-tabs>
</template>

<script setup>
import { ref } from 'vue'
import { ElMessage } from 'element-plus'
import { writeClipboardText } from '@/shared/clipboard'

defineProps({
  example: { type: Object, required: true },
  parameters: { type: Array, required: true },
  returnCases: { type: Array, required: true },
  binding: { type: String, default: '' }
})

const activeTab = ref('code')

async function copySnippet(code) {
  try {
    await writeClipboardText(code)
    ElMessage.success('代码已复制')
  } catch {
    ElMessage.warning('复制失败，请选中代码手动复制')
  }
}
</script>

<style scoped>
.example-text {
  margin: 0 0 12px;
  line-height: 1.65;
  overflow-wrap: anywhere;
}

.example-parameters {
  width: 100%;
  margin-bottom: 12px;
  border-collapse: collapse;
  text-align: left;
  line-height: 1.5;
}

.example-parameters th,
.example-parameters td {
  padding: 6px 8px;
  border: 1px solid var(--el-border-color-light);
  overflow-wrap: anywhere;
  vertical-align: top;
}

.example-parameters thead {
  background: var(--el-fill-color-light);
}

.example-parameters tbody th {
  font-weight: normal;
}

.example-snippet {
  margin-bottom: 12px;
  overflow: hidden;
  border: 1px solid var(--el-border-color-light);
  border-radius: 8px;
}

.example-snippet__header {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 8px 12px;
  background: var(--el-fill-color-light);
  overflow-wrap: anywhere;
}

.example-snippet pre {
  margin: 0;
  padding: 12px;
  overflow-x: auto;
  background: var(--el-bg-color);
  color: var(--el-text-color-primary);
  font-size: 13px;
  line-height: 1.6;
}

.example-steps {
  margin: 0 0 12px;
  padding-left: 24px;
  line-height: 1.7;
}

.example-steps li + li {
  margin-top: 8px;
}

.example-return-case + .example-return-case {
  margin-top: 16px;
  padding-top: 16px;
  border-top: 1px solid var(--el-border-color-light);
}

.example-return-case h4 {
  margin: 0 0 8px;
  overflow-wrap: anywhere;
}
</style>

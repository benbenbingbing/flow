// 每项映射依次记录设计器的来源路径、Provider 的入参名、用途和示例值。
export const formEventDetails = {
  FORM_OPEN: {
    inputs: [
      ['input.mode', 'mode', '打开方式。新增时为 create，编辑时为 edit。', '"create"'],
      ['recordId', 'recordId', '编辑时提供的原记录 ID。新增时为空。', 'null'],
      ['input.params.projectId', 'projectId', '先在表单「输入参数」声明 projectId，再由打开表单的入口传入。', '"project-101"']
    ],
    setting: '如只在新增时执行，条件选「打开方式等于新增」。',
    step: '打开新增表单，在服务端日志中核对 mode 和页面参数。'
  },
  FORM_SAVE: {
    effect: 'WRITE',
    alternative: '内置保存使用「新增数据（DATA_CREATE）」或「修改数据（DATA_UPDATE）」。需要在正式提交数据上做校验或加工时，可配置「提交前处理（BEFORE_SUBMIT）」。'
  },
  FORM_RESET: {
    inputs: [
      ['input.mode', 'mode', '当前表单模式。', '"edit"'],
      ['recordId', 'recordId', '当前编辑记录的 ID。', '"r-101"'],
      ['input.form.projectCode', 'projectCode', '恢复初始快照之后的表单字段值。', '"PRJ-001"']
    ],
    step: '在已发布表单修改项目编码，再点击「重置」，检查日志是否打印了恢复后的值。'
  },
  FORM_CLOSE: {
    inputs: [
      ['input.mode', 'mode', '关闭前的打开模式。新增保存后仍为 create。', '"create"'],
      ['input.reason', 'reason', '关闭原因。saved 为保存成功，cancel 为取消，dismiss 为关闭按钮或按 Esc，event 为其他事件关闭。', '"saved"'],
      ['recordId', 'recordId', '打开表单时对应的记录 ID。新增入口为空。', 'null'],
      ['input.savedRecordId', 'savedRecordId', '保存成功后生成或更新的记录 ID。取消或直接关闭时为空。', '"r-102"']
    ],
    setting: '如只在保存后执行，条件选「关闭原因等于保存成功」。',
    step: '保存一条记录，核对日志中的关闭原因和保存后的记录 ID。'
  },
  DETAIL_LOAD: {
    inputs: [
      ['recordId', 'recordId', '已发布表单的详情请求所加载的实体记录。', '"r-101"']
    ],
    step: '通过已发布表单加载一条已有记录，核对日志中的记录 ID。',
    keepDefault: true
  },
  DATA_CREATE: {
    effect: 'WRITE',
    inputs: [
      ['input.data.projectCode', 'projectCode', '本次提交的业务字段。将 projectCode 换成实际字段编码。', '"PRJ-001"'],
      ['input.startProcess', 'startProcess', '保存时是否发起流程。', 'false']
    ],
    step: '在新增模式保存一条记录，核对日志中的提交字段和发起流程标记。',
    keepDefault: true
  },
  DATA_UPDATE: {
    effect: 'WRITE',
    inputs: [
      ['recordId', 'recordId', '本次更新的实体记录 ID。', '"r-101"'],
      ['input.data.projectCode', 'projectCode', '本次提交的业务字段。将 projectCode 换成实际字段编码。', '"PRJ-002"']
    ],
    step: '打开已有记录，修改字段并保存，核对日志中的记录 ID 和提交字段。',
    keepDefault: true
  },
  AFTER_LOAD: {
    inputs: [
      ['input.mode', 'mode', '表单的加载模式。', '"edit"'],
      ['data.projectCode', 'projectCode', '当前加载的数据，其中也可包含前序步骤的回填值。', '"PRJ-001"']
    ],
    step: '可在新增、编辑或查看模式中打开已发布表单，检查此时读到的字段值。'
  },
  BEFORE_SUBMIT: {
    effect: 'WRITE',
    inputs: [
      ['input.mode', 'mode', '本次提交对应的表单模式。', '"edit"'],
      ['input.recordId', 'recordId', '现有记录 ID。新增尚未分配时可能为空。', '"r-101"'],
      ['data.projectCode', 'projectCode', '服务端本次处理的表单字段值。', '"PRJ-002"']
    ],
    setting: '如需在浏览器提前校验，步骤须同时启用浏览器预校验并声明无副作用。',
    step: '执行正式提交，检查服务端日志中的字段值。'
  },
  FIELD_CHANGE: {
    inputs: [
      ['input.value', 'fieldValue', '触发事件的当前字段值。', '"高优先级"'],
      ['recordId', 'recordId', '当前编辑记录的 ID。', '"r-101"']
    ],
    step: '在发布表单中修改一个支持事件的字段。只针对某个字段时，可在该字段的「事件与回填」配置。'
  },
  ENTITY_SELECTED: {
    inputs: [
      ['input.value', 'fieldValue', '选择器更新到当前字段里的值。', '"customer-101"'],
      ['selection.id', 'selectedId', '单选实体时，从所选记录读取的 ID。', '"customer-101"'],
      ['input.form.projectCode', 'projectCode', '当前表单草稿中其他字段的值。', '"PRJ-001"']
    ],
    step: '发布后在支持实体选择的字段中选一条记录。需要为单个字段回填时，可在该字段的「事件与回填」配置。'
  },
  FIELD_BUTTON_CLICK: {
    inputs: [
      ['input.value', 'fieldValue', '组件触发字段按钮事件时所在字段的值。', '"PRJ-001"'],
      ['recordId', 'recordId', '表单当前记录的 ID。', '"r-101"']
    ],
    step: '使用声明支持 FIELD_BUTTON_CLICK 的字段组件，发布后点击该组件的业务按钮。'
  },
  SUBFORM_LOAD: {
    alternative: '子表没有行时，可在「子页面 → 子表数据源」配置「子表行加载（SUBFORM_ROWS）」，通过接口返回初始行。'
  },
  SUBFORM_SAVE: {
    effect: 'WRITE',
    alternative: '子表数据随主表提交。要读取单行数据，可在子表数据源配置「提交前处理（BEFORE_SUBMIT）」。'
  },
  FORM_BUTTON_CLICK: {
    example: 'formButtonEvent',
    step: '这里配置表单级默认步骤。将实际按钮设为「业务接口 / 事件链」，检查按钮继承后的事件链有且只有一个主处理。'
  }
}

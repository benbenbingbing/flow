import { createRouter, createWebHistory } from 'vue-router'
import { ElMessage } from 'element-plus'
import { useUserStore } from '@/stores/user'
import { getPermissions } from '@/api/auth'
import { restoreAuthSession } from '@/shared/request'
import { webBase } from '@/shared/deployment-path'
import { authReturnTarget, authRouteLocation, resolveLoginRedirect } from '@/shared/login-redirect'
import Layout from '@/views/Layout.vue'

// 页面采用菜单模块前缀；旧地址只负责重定向，避免历史书签直接失效。
const legacyMenuRouteRedirects = [
  { path: '/system/group', redirect: '/config/process-user-groups' },
  { path: '/system/list-column-templates', redirect: '/config/list-column-templates' },
  { path: '/system/extensions', redirect: '/dev/extensions' },
  { path: '/system/interface-services', redirect: '/dev/extensions?type=INTERFACE' },
  { path: '/manual/interface-service', redirect: '/dev/extensions?type=INTERFACE' },
  { path: '/system/dev-guide', redirect: '/dev/manual/list-field-extension' },
  { path: '/system/list-field-guide', redirect: '/dev/manual/list-field-extension-v2' },
  { path: '/system/custom-list-guide', redirect: '/dev/manual/custom-list' },
  { path: '/system/custom-form-guide', redirect: '/dev/manual/custom-form' },
  { path: '/system/flow-action-guide', redirect: '/dev/manual/flow-actions' },
  { path: '/process/sla-policies', redirect: '/system/sla/policies' },
  { path: '/process/sla-monitor', redirect: '/system/sla/monitor' }
]

/**
 * 路由配置
 */
const routes = [
  // 登录页面
  {
    path: '/login',
    name: 'Login',
    component: () => import('@/views/Login.vue'),
    meta: { title: '登录', public: true }
  },
  {
    path: '/change-password',
    name: 'ChangePassword',
    component: () => import('@/views/ChangePassword.vue'),
    meta: { title: '修改密码' }
  },
  // 主布局
  {
    path: '/',
    component: Layout,
    redirect: '/home',
    children: [
      // 首页 - 待办/已办/我发起的
      {
        path: '/home',
        name: 'Home',
        component: () => import('@/views/Home.vue'),
        meta: { title: '首页' }
      },
      // 流程管理
      {
        path: '/process',
        name: 'ProcessList',
        component: () => import('@/views/ProcessList.vue'),
        meta: { title: '流程管理' }
      },
      {
        path: '/process/design/:id?',
        name: 'ProcessDesign',
        component: () => import('@/views/ProcessDesign.vue'),
        meta: { title: '流程设计', activeMenu: '/process' }
      },
      // 实体管理
      {
        path: '/entity',
        name: 'EntityList',
        component: () => import('@/views/EntityList.vue'),
        meta: { title: '实体管理' }
      },
      {
        path: '/entity/design/:id',
        name: 'EntityDesign',
        component: () => import('@/views/EntityDesign.vue'),
        meta: {
          title: '实体设计',
          activeMenu: '/entity',
          requiredPermissions: ['entity:definition:view']
        }
      },
      {
        path: '/entity/data/:code',
        name: 'LegacyEntityDataRedirect',
        component: () => import('@/views/entity/LegacyEntityDataRedirect.vue'),
        meta: { title: '打开业务数据', activeMenu: '/entity', deprecated: true }
      },
      // entityCode + listKey 驱动的通用实体列表
      {
        path: '/entity-list/:entityCode/:listKey',
        name: 'EntityListRuntime',
        component: () => import('@/views/entity/EntityDataList.vue'),
        meta: { title: '实体数据列表' }
      },
      // 实体列表配置
      {
        path: '/entity-list-config/:entityId',
        name: 'EntityListConfig',
        component: () => import('@/views/EntityListConfig.vue'),
        meta: { title: '实体列表配置', activeMenu: '/entity' }
      },
      {
        path: '/entity-list-config/design/:id',
        name: 'EntityListConfigDesign',
        component: () => import('@/views/EntityListConfigDesign.vue'),
        meta: { title: '列表配置设计', activeMenu: '/entity' }
      },
      // 实体表单管理
      {
        path: '/entity-form/list-by-entity/:entityId',
        name: 'EntityFormList',
        component: () => import('@/views/EntityFormList.vue'),
        meta: { title: '实体表单', activeMenu: '/entity' }
      },
      {
        path: '/entity-form/design/:id',
        name: 'EntityFormDesign',
        component: () => import('@/views/EntityFormDesignByEntity.vue'),
        meta: { title: '表单设计', activeMenu: '/entity' }
      },
      // 用户手册
      {
        path: '/manual',
        redirect: '/manual/quick-start'
      },
      {
        path: '/manual/quick-start',
        name: 'QuickStartManual',
        component: () => import('@/views/manual/QuickStartManual.vue'),
        meta: { title: '快速开始' }
      },
      {
        path: '/manual/entity',
        name: 'EntityManual',
        component: () => import('@/views/manual/EntityManual.vue'),
        meta: { title: '实体配置手册' }
      },
      {
        path: '/manual/process',
        name: 'ProcessManual',
        component: () => import('@/views/manual/ProcessManual.vue'),
        meta: { title: '流程管理手册' }
      },
      {
        path: '/manual/open-integration',
        name: 'OpenIntegrationManual',
        component: () => import('@/views/manual/OpenIntegrationManual.vue'),
        meta: { title: '开放集成手册' }
      },
      {
        path: '/manual/embed-integration',
        name: 'EmbedIntegrationManual',
        component: () => import('@/views/manual/EmbedIntegrationManual.vue'),
        meta: { title: '嵌入集成手册' }
      },
      // 流程进度查看
      {
        path: '/process/progress/:instanceId',
        name: 'ProcessProgress',
        component: () => import('@/views/ProcessProgress.vue'),
        meta: { title: '流程进度', activeMenu: '/process' }
      },
      // 配置与系统后台页面；侧栏中的实际分组由后端 sys_menu 菜单树决定。
      {
        path: '/config',
        redirect: '/config/process-user-groups'
      },
      {
        path: '/system/menu',
        name: 'MenuManagement',
        component: () => import('@/views/system/Menu.vue'),
        meta: { title: '菜单管理' }
      },
      {
        path: '/system/user',
        name: 'UserManagement',
        component: () => import('@/views/system/User.vue'),
        meta: { title: '用户管理' }
      },
      {
        path: '/system/task-handover',
        name: 'TaskHandoverManagement',
        component: () => import('@/views/system/TaskHandoverManagement.vue'),
        meta: { title: '人员交接', requiredPermissions: ['system:task-handover:view'] }
      },
      {
        path: '/system/role',
        name: 'RoleManagement',
        component: () => import('@/views/system/Role.vue'),
        meta: { title: '角色管理' }
      },
      {
        path: '/config/process-user-groups',
        name: 'GroupManagement',
        component: () => import('@/views/system/Group.vue'),
        meta: { title: '流程用户组' }
      },
      {
        path: '/system/org',
        name: 'OrganizationManagement',
        component: () => import('@/views/system/Organization.vue'),
        meta: { title: '组织部门管理' }
      },
      {
        path: '/system/position',
        name: 'PositionManagement',
        component: () => import('@/views/system/Position.vue'),
        meta: {
          title: '职务管理',
          requiredPermissions: ['system:position:view']
        }
      },
      {
        path: '/system/dict',
        name: 'DictManagement',
        component: () => import('@/views/system/Dict.vue'),
        meta: { title: '字典设置' }
      },
      {
        path: '/system/settings',
        name: 'GlobalSettings',
        component: () => import('@/views/system/GlobalSettings.vue'),
        meta: {
          title: '全局设置',
          requiredPermissions: ['system:setting:view', 'system:setting:manage']
        }
      },
      {
        path: '/system/external-systems',
        name: 'ExternalSystemManagement',
        component: () => import('@/views/system/ExternalSystem.vue'),
        meta: {
          title: '外部系统',
          requiredPermissions: [
            'system:external-system:view',
            'system:external-system:manage'
          ]
        }
      },
      {
        path: '/system/work-calendars',
        name: 'WorkCalendarManagement',
        component: () => import('@/views/system/WorkCalendarManagement.vue'),
        meta: {
          title: '工作日历',
          requiredPermissions: ['system:work-calendar:view']
        }
      },
      {
        path: '/system/sla',
        redirect: '/system/sla/policies'
      },
      {
        path: '/system/sla/policies',
        name: 'TaskSlaPolicyManagement',
        component: () => import('@/views/process/TaskSlaPolicyManagement.vue'),
        meta: {
          title: 'SLA策略',
          requiredPermissions: ['process:sla-policy:view']
        }
      },
      {
        path: '/system/sla/monitor',
        name: 'TaskSlaMonitor',
        component: () => import('@/views/process/TaskSlaMonitor.vue'),
        meta: {
          title: 'SLA监控',
          requiredPermissions: ['process:sla:monitor']
        }
      },
      {
        path: '/system/audit-logs',
        name: 'SystemAudit',
        component: () => import('@/views/system/SystemAudit.vue'),
        meta: {
          title: '系统日志',
          requiredPermissions: ['system:audit:list']
        }
      },
      {
        path: '/dev/extensions',
        name: 'ExtensionManagement',
        component: () => import('@/views/system/ExtensionManagement.vue'),
        meta: {
          title: '扩展管理',
          requiredPermissions: ['system:extension:list']
        }
      },
      {
        path: '/system/open-integration',
        name: 'OpenIntegration',
        component: () => import('@/views/system/OpenIntegration.vue'),
        meta: {
          title: '开放集成',
          requiredPermissions: ['system:integration:view']
        }
      },
      {
        path: '/system/embed-management',
        name: 'EmbedManagement',
        component: () => import('@/views/system/EmbedManagement.vue'),
        meta: {
          title: '嵌入集成',
          requiredPermissions: [
            'system:embed:view',
            'system:embed:manage',
            'system:embed:identity-manage',
            'system:embed:session-revoke'
          ]
        }
      },
      {
        path: '/config/list-column-templates',
        name: 'ListColumnTemplateManagement',
        component: () => import('@/views/system/ListColumnTemplateManagement.vue'),
        meta: {
          title: '列表列模板',
          requiredPermissions: ['system:list-column-template:view']
        }
      },
      {
        path: '/system/entity-versions',
        name: 'EntityVersionManagement',
        component: () => import('@/views/system/EntityVersionManagement.vue'),
        meta: {
          title: '数据版本',
          requiredPermissions: ['entity:version:config:list']
        }
      },
      {
        path: '/system/config-migration',
        name: 'ConfigMigration',
        component: () => import('@/views/system/ConfigMigration.vue'),
        meta: {
          title: '配置迁移',
          developerOnly: true,
          requiredPermissions: ['config-migration:list']
        }
      },
      {
        path: '/system/history-import',
        name: 'HistoryImport',
        component: () => import('@/views/system/HistoryImport.vue'),
        meta: { title: '历史数据导入', requiredPermissions: ['history-import:read'] }
      },
      {
        path: '/system/assignee-incidents',
        name: 'AssigneeIncidentManagement',
        component: () => import('@/views/system/AssigneeIncidentManagement.vue'),
        meta: {
          title: '空办理人事件',
          requiredPermissions: ['process:assignee-incident:list']
        }
      },
      {
        path: '/dev',
        redirect: '/dev/manual/list-field-extension'
      },
      {
        path: '/dev/manual',
        redirect: '/dev/manual/list-field-extension'
      },
      {
        path: '/dev/manual/list-field-extension',
        name: 'DevGuide',
        component: () => import('@/views/system/DevGuide.vue'),
        meta: { title: '列表字段扩展', developerOnly: true }
      },
      {
        path: '/dev/manual/list-field-extension-v2',
        name: 'ListFieldExtensionGuide',
        component: () => import('@/views/system/ListFieldExtensionGuide.vue'),
        meta: { title: '列表字段扩展2', developerOnly: true }
      },
      {
        path: '/dev/manual/custom-list',
        name: 'CustomListGuide',
        component: () => import('@/views/system/CustomListGuide.vue'),
        meta: { title: '自定义列表组件', developerOnly: true }
      },
      {
        path: '/dev/manual/custom-form',
        name: 'CustomFormGuide',
        component: () => import('@/views/system/CustomFormGuide.vue'),
        meta: { title: '自定义表单组件', developerOnly: true }
      },
      {
        path: '/dev/manual/flow-actions',
        name: 'FlowActionGuide',
        component: () => import('@/views/system/FlowActionGuide.vue'),
        meta: { title: '流程动作', developerOnly: true }
      },
      ...legacyMenuRouteRedirects
    ]
  },
  // 未知地址保留原路径并给出明确反馈，避免静默跳转造成误解。
  {
    path: '/:pathMatch(.*)*',
    name: 'NotFound',
    component: () => import('@/views/NotFound.vue'),
    meta: { title: '页面不存在' }
  }
]

const router = createRouter({
  history: createWebHistory(webBase),
  routes
})

// 路由守卫
router.beforeEach(async (to, from, next) => {
  const userStore = useUserStore()

  await restoreAuthSession()
  
  // 恢复用户信息（刷新页面后）
  if (!userStore.userInfo) {
    userStore.restoreUserInfo()
  }
  
  // 判断是否需要登录
  const isPublic = to.meta?.public === true
  const isLoggedIn = userStore.isLoggedIn
  
  if (!isPublic && !isLoggedIn) {
    // 完整业务地址随登录 URL 保留，刷新或登录失败重试都不会丢失任务参数。
    next(authRouteLocation('/login', authReturnTarget(to)))
    return
  }
  
  if (to.path === '/login' && isLoggedIn) {
    next(userStore.userInfo?.passwordResetRequired
      ? authRouteLocation('/change-password', to.query?.redirect)
      : resolveLoginRedirect(to.query?.redirect))
    return
  }

  if (isLoggedIn && userStore.userInfo?.passwordResetRequired) {
    // 待改密会话不能请求业务权限（后端返回 428）。改密页直接放行，
    // 避免继续加载权限触发整页跳转，也不受业务菜单禁用配置影响。
    next(to.path === '/change-password' ? undefined
      : authRouteLocation('/change-password', authReturnTarget(to)))
    return
  }

  if (!isPublic && userStore.permissions.length === 0) {
    try {
      const permissions = await getPermissions()
      userStore.setPermissions(permissions || [])
    } catch {
      // 请求拦截器负责展示鉴权失败；这里按最小权限继续判断。
    }
  }

  if (to.meta?.developerOnly) {
    const roleCodes = userStore.roles.map(role => typeof role === 'string' ? role : role?.roleCode)
    const requiredPermissions = to.meta.requiredPermissions || []
    const hasRequiredPermission = requiredPermissions.some(permission =>
      userStore.permissions.includes(permission)
    )
    const canAccessDeveloperArea = userStore.isSuperAdmin
      || roleCodes.includes('admin')
      || userStore.permissions.includes('*')
      || hasRequiredPermission
    if (!canAccessDeveloperArea) {
      ElMessage.warning('该页面面向系统管理员和开发人员，当前账号无权访问')
      next('/home')
      return
    }
  }

  if (!to.meta?.developerOnly && to.meta?.requiredPermissions?.length) {
    const hasRequiredPermission = userStore.isSuperAdmin
      || userStore.permissions.includes('*')
      || to.meta.requiredPermissions.some(permission =>
        userStore.permissions.includes(permission)
      )
    if (!hasRequiredPermission) {
      ElMessage.warning('当前账号无权访问该页面')
      next('/home')
      return
    }
  }

  // 拦截被禁用的菜单路径
  try {
    const disabledPaths = JSON.parse(localStorage.getItem('disabled_menu_paths') || '[]')
    const isDisabled = disabledPaths.some(path => {
      // 支持精确匹配和子路径匹配（如 /entity 匹配 /entity/list/project_nitiation）
      if (path.includes('?')) {
        const menu = router.resolve(path)
        return menu.query.listEntryMenu
          ? to.path === menu.path && to.query.listEntryMenu === menu.query.listEntryMenu
          : to.fullPath === path
      }
      return to.path === path || to.path.startsWith(path + '/')
    })
    if (isDisabled) {
      ElMessage.warning('该菜单已被禁用，无法访问')
      next('/home')
      return
    }
  } catch (e) {}
  
  next()
})

export default router

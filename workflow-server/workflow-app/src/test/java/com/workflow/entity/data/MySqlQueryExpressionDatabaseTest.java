package com.workflow.entity.data;

import com.workflow.admin.identity.position.infrastructure.persistence.mapper.SysPositionMapper;
import com.workflow.admin.identity.user.infrastructure.persistence.mapper.SysUserMapper;
import com.workflow.admin.authorization.menu.infrastructure.persistence.mapper.SysMenuMapper;
import com.workflow.admin.authorization.role.infrastructure.persistence.mapper.SysRoleMapper;
import com.workflow.admin.authorization.role.infrastructure.persistence.mapper.SysRoleMenuMapper;
import com.workflow.admin.identity.group.infrastructure.persistence.mapper.SysGroupMapper;
import com.workflow.admin.dictionary.infrastructure.persistence.mapper.SysDictMapper;
import com.workflow.admin.organization.infrastructure.persistence.mapper.SysOrganizationMapper;
import com.workflow.embed.management.infrastructure.persistence.EmbedAccessMapper;
import org.apache.ibatis.reflection.SystemMetaObject;
import com.workflow.entity.form.infrastructure.persistence.mapper.EntityFormMapper;
import com.workflow.entity.version.infrastructure.persistence.mapper.EntityRecordVersionMapper;
import com.workflow.entity.ui.infrastructure.persistence.mapper.UiConfigReleaseMapper;
import com.workflow.entity.ui.infrastructure.persistence.mapper.UiEventBindingMapper;
import com.workflow.process.cc.infrastructure.persistence.mapper.ProcessCcRecordMapper;
import com.workflow.process.definition.infrastructure.persistence.mapper.ProcessDefinitionConfigMapper;
import com.workflow.entity.data.MySqlRuntimePaginationDatabaseTest.Fixture;
import com.workflow.entity.data.MySqlWriteAttemptDatabaseTest.Harness;
import java.time.LocalDateTime;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import static org.junit.jupiter.api.Assertions.*;

/** 用原 MySQL 表达式作对照，覆盖绑定模式、0/1 映射、空排除参数及撤销条件的真实执行。 */
@EnabledIfEnvironmentVariable(named = "FLOW_MYSQL_TEST_URL", matches = ".+")
class MySqlQueryExpressionDatabaseTest {
    @Test void organizationPrefixKeepsNullFromWideningReadsOrUpdatesAndRollsBack() {
        try(var f=new Fixture()) {
            f.table("sys_organization","id VARCHAR(64) PRIMARY KEY,path VARCHAR(200),deleted INT,org_code VARCHAR(64),org_name VARCHAR(100),type VARCHAR(20),business_level_code VARCHAR(64),parent_id VARCHAR(64),level INT,sort_order INT,leader_id VARCHAR(64),leader_name VARCHAR(100),phone VARCHAR(40),email VARCHAR(100),address VARCHAR(200),status VARCHAR(20),description TEXT,create_time DATETIME,update_time DATETIME");
            var h=new Harness(f,SysOrganizationMapper.class);var mapper=h.mapper(SysOrganizationMapper.class);
            h.jdbc.update("INSERT INTO sys_organization(id,path,deleted) VALUES ('a','/root/a/',0),('b','/root/b/',0),('other','/other/',0),('deleted','/root/gone/',1)");
            assertEquals(Set.of("a","b"),new HashSet<>(mapper.selectAllChildrenByPath("/root/").stream().map(row->row.getId()).toList()));
            assertTrue(mapper.selectAllChildrenByPath(null).isEmpty());
            assertEquals(0,mapper.updateChildrenPath(null,"/new/"));
            assertEquals(3,mapper.selectAllChildrenByPath("").size());
            h.tx.executeWithoutResult(status->{
                assertEquals(2,mapper.updateChildrenPath("/root/","/new/"));
                assertEquals("/new/a/",h.jdbc.queryForObject("SELECT path FROM sys_organization WHERE id='a'",String.class));
                assertEquals("/other/",h.jdbc.queryForObject("SELECT path FROM sys_organization WHERE id='other'",String.class));
                assertEquals("/root/gone/",h.jdbc.queryForObject("SELECT path FROM sys_organization WHERE id='deleted'",String.class));
                assertEquals(2,mapper.updateChildrenPath("/new/",null));
                assertNull(h.jdbc.queryForObject("SELECT path FROM sys_organization WHERE id='a'",String.class));
                status.setRollbackOnly();
            });
            assertEquals(2,mapper.selectAllChildrenByPath("/root/").size());
        }
    }

    @Test void existenceQueriesMapNumbersToBooleansAndTreatAbsentExclusionAsAnInsertCheck() {
        try (var f = new Fixture()) {
            var cases = List.of(
                    new Existence(SysUserMapper.class,"sys_user","username","existsUsername","username",true),
                    new Existence(SysMenuMapper.class,"sys_menu","perm","existsPerm","perm",true),
                    new Existence(SysRoleMapper.class,"sys_role","role_code","existsRoleCode","roleCode",true),
                    new Existence(SysDictMapper.class,"sys_dict","dict_code","existsDictCode","dictCode",true),
                    new Existence(SysGroupMapper.class,"sys_group","group_code","existsGroupCode","groupCode",false),
                    new Existence(SysOrganizationMapper.class,"sys_organization","org_code","existsCode","orgCode",true),
                    new Existence(EntityFormMapper.class,"entity_form","form_key","existsFormKey","formKey",true));
            for (var item : cases) f.table(item.table(), "id VARCHAR(64) PRIMARY KEY, " + item.column() + " VARCHAR(100), entity_id VARCHAR(64), deleted INT");
            var h = new Harness(f, cases.stream().map(Existence::mapper).toArray(Class<?>[]::new));
            for (var item : cases) {
                h.jdbc.update("INSERT INTO " + item.table() + " VALUES ('self','match','entity',0),('deleted','old','entity',1)");
                var params = new HashMap<String,Object>(); params.put(item.parameter(),"match"); params.put("entityId","entity");
                for (String excluded : new String[]{null,"","other","self"}) {
                    params.put("excludeId",excluded);
                    assertEquals(!"self".equals(excluded), bool(h,item.mapper(),item.method(),params),item.table());
                }
                params.put("excludeId", ""); params.put(item.parameter(),"missing' OR 1=1 --");
                assertFalse(bool(h,item.mapper(),item.method(),params));
                params.put(item.parameter(),"old"); assertEquals(!item.filtersDeleted(),bool(h,item.mapper(),item.method(),params));
            }
        }
    }

    /** DISTINCT 必须在数据库中执行，以保留不区分大小写及重音的权限去重口径。 */
    @Test void entityPermissionsKeepDatabaseCollationDistinctAndScope() {
        try (var f = new Fixture()) {
            f.table("sys_menu", "id VARCHAR(64) PRIMARY KEY,entity_code VARCHAR(64),perm VARCHAR(100),menu_type VARCHAR(10),status VARCHAR(10),deleted INT");
            var h = new Harness(f, SysMenuMapper.class);
            h.jdbc.update("INSERT INTO sys_menu VALUES ('1','asset','READ','F','0',0),('2','asset','read','F','0',0),('3','asset','réad','F','0',0),('4','asset','WRITE','F','0',0),('5','asset','hidden','F','0',1),('6','other','foreign','F','0',0),('7','asset','','F','0',0),('8','asset',NULL,'F','0',0)");
            var expected = new HashSet<>(h.jdbc.queryForList("SELECT DISTINCT perm FROM sys_menu WHERE entity_code='asset' AND menu_type='F' AND status='0' AND deleted=0 AND NULLIF(perm,'') IS NOT NULL", String.class));
            assertEquals(2, expected.size());
            assertEquals(expected, h.mapper(SysMenuMapper.class).selectPermsByEntityCode("asset"));
        }
    }

    @Test void aggregateAndLimitedExistenceQueriesKeepBootstrapChildrenMembershipAndHistoryScope() {
        try (var f = new Fixture()) {
            f.table("sys_user","id VARCHAR(64) PRIMARY KEY,username VARCHAR(64),status CHAR(1),deleted INT,password VARCHAR(100)");
            f.table("sys_menu","id VARCHAR(64) PRIMARY KEY,parent_id VARCHAR(64),deleted INT");
            f.table("sys_role_menu","role_id VARCHAR(64),menu_id VARCHAR(64)");
            f.table("process_definition_config","process_key VARCHAR(64),deleted INT");
            f.table("entity_record_version","id VARCHAR(64),entity_code VARCHAR(64)");
            var h = new Harness(f,SysUserMapper.class,SysMenuMapper.class,SysRoleMenuMapper.class,ProcessDefinitionConfigMapper.class,EntityRecordVersionMapper.class);
            h.jdbc.update("INSERT INTO sys_user VALUES ('1','admin','1',0,'hash')");
            assertTrue(h.mapper(SysUserMapper.class).isBootstrapAdministratorPending("hash"));
            assertFalse(h.mapper(SysUserMapper.class).isBootstrapAdministratorPending("wrong"));
            h.jdbc.update("UPDATE sys_user SET status='0'"); assertFalse(h.mapper(SysUserMapper.class).isBootstrapAdministratorPending("hash"));
            h.jdbc.update("INSERT INTO sys_menu VALUES ('a','p',0),('b','gone',1)");
            assertTrue(h.mapper(SysMenuMapper.class).hasChildren("p")); assertFalse(h.mapper(SysMenuMapper.class).hasChildren("gone"));
            h.jdbc.update("INSERT INTO sys_role_menu VALUES ('r','m'),('r','m')");
            assertTrue(h.mapper(SysRoleMenuMapper.class).existsRoleMenu("r","m")); assertFalse(h.mapper(SysRoleMenuMapper.class).existsRoleMenu("r","other"));
            h.jdbc.update("INSERT INTO process_definition_config VALUES ('p',0),('gone',1)");
            assertTrue(h.mapper(ProcessDefinitionConfigMapper.class).existsByProcessKey("p")); assertFalse(h.mapper(ProcessDefinitionConfigMapper.class).existsByProcessKey("gone"));
            assertFalse(h.mapper(EntityRecordVersionMapper.class).existsByEntityCode("asset"));
            h.jdbc.update("INSERT INTO entity_record_version VALUES ('1','asset'),('2','asset'),('3','other')");
            assertTrue(h.mapper(EntityRecordVersionMapper.class).existsByEntityCode("asset"));
            assertFalse(h.mapper(EntityRecordVersionMapper.class).existsByEntityCode("asset' OR 1=1 --"));
        }
    }

    @Test void ccSearchMatchesLegacyContainsForWildcardsQuotesUnicodeAndNullFilters() {
        try (var f = new Fixture()) {
            f.table("process_cc_record","id VARCHAR(64) PRIMARY KEY,cc_user_id VARCHAR(64),deleted INT,process_name VARCHAR(200),data_name VARCHAR(200),node_name VARCHAR(200),business_key VARCHAR(200),comment TEXT,operator_name VARCHAR(200),create_time DATETIME,process_instance_id VARCHAR(64),process_definition_id VARCHAR(64),process_key VARCHAR(100),node_id VARCHAR(64),cc_user_name VARCHAR(100),cc_type VARCHAR(40),cc_timing VARCHAR(40),operator_id VARCHAR(64),source_task_id VARCHAR(64),source_type VARCHAR(40),recipient_rule_snapshot TEXT,unique_key VARCHAR(200),read_status VARCHAR(20),read_time DATETIME,update_time DATETIME");
            var h = new Harness(f,ProcessCcRecordMapper.class); var mapper=h.mapper(ProcessCcRecordMapper.class);
            int id=0;
            for (String text:List.of("10","O'Neil","百分比100%","under_score","back\\slash","中文审批")) {
                h.jdbc.update("INSERT INTO process_cc_record(id,cc_user_id,deleted,process_name,operator_name,create_time) VALUES (?,'u',0,?,'办理人',?)",Integer.toString(++id),text,LocalDateTime.of(2026,1,1,0,0).plusSeconds(id));
            }
            h.jdbc.update("INSERT INTO process_cc_record(id,cc_user_id,deleted,process_name) VALUES ('foreign','other',0,'10'),('deleted','u',1,'10')");
            for (String keyword:new String[]{null,"","10","O'Neil","%","_","\\","中文","x' OR 1=1 --"}) {
                String where=" FROM process_cc_record WHERE cc_user_id='u' AND deleted=0";
                Object[] values=new Object[0];
                if(keyword!=null&&!keyword.isEmpty()) {
                    where+=" AND (process_name LIKE CONCAT('%',?,'%') OR data_name LIKE CONCAT('%',?,'%') OR node_name LIKE CONCAT('%',?,'%') OR business_key LIKE CONCAT('%',?,'%') OR comment LIKE CONCAT('%',?,'%'))";
                    values=new Object[]{keyword,keyword,keyword,keyword,keyword};
                }
                var expected=h.jdbc.queryForList("SELECT id"+where+" ORDER BY create_time DESC",String.class,values);
                assertEquals(expected,mapper.findByCcUserIdFiltered("u",keyword,null,null,null,0,100).stream().map(row->row.getId()).toList());
                assertEquals(expected.size(),mapper.countByCcUserIdFiltered("u",keyword,null,null,null));
            }
            assertEquals(6,mapper.countByCcUserIdFiltered("u",null,"办理",null,null));
            assertEquals(0,mapper.countByCcUserIdFiltered("u",null,"不存在",null,null));
            assertEquals(2,mapper.findByCcUserIdFiltered("u",null,null,null,null,2,2).size());
        }
    }

    @Test void positionReferenceSumKeepsThreeSourcesDeletionAndNullPatternBehavior() {
        try (var f = new Fixture()) {
            f.table("process_node_config","config_json TEXT,deleted INT");
            f.table("process_definition_config","bpmn_xml TEXT,deleted INT");
            f.table("process_version_history","bpmn_xml TEXT,deleted INT");
            var h=new Harness(f,SysPositionMapper.class); var mapper=h.mapper(SysPositionMapper.class);
            assertEquals(0,mapper.countProcessReferences("LEADER"));
            for(String table:List.of("process_node_config","process_definition_config","process_version_history"))
                h.jdbc.update("INSERT INTO "+table+" VALUES ('UNIT_LEADER',0),('UNIT_LEADER',1),('OTHER',0),(NULL,0)");
            assertEquals(3,mapper.countProcessReferences("LEADER"));
            assertEquals(6,mapper.countProcessReferences("%"));
            assertEquals(0,mapper.countProcessReferences(null));
            assertEquals(0,mapper.countProcessReferences("x' OR 1=1 --"));
        }
    }

    @Test void uiReferenceCandidatePatternsPreserveRawDocumentAndBlankSemantics() {
        try(var f=new Fixture()) {
            f.table("ui_config_release","id VARCHAR(64) PRIMARY KEY,config_type VARCHAR(20),config_id VARCHAR(64),version INT,status VARCHAR(20),snapshot_document LONGTEXT,content_hash VARCHAR(64),description TEXT,release_mode VARCHAR(20),base_release_id VARCHAR(64),risk_level VARCHAR(20),rollout_scope VARCHAR(40),patch_document LONGTEXT,override_risk INT,override_reason TEXT,published_by VARCHAR(64),published_at DATETIME");
            f.table("ui_event_binding","id VARCHAR(64) PRIMARY KEY,owner_type VARCHAR(20),owner_id VARCHAR(64),target_type VARCHAR(20),target_key VARCHAR(64),event_code VARCHAR(64),deleted INT,steps_document LONGTEXT,inheritance_mode VARCHAR(20),revision INT,enabled INT,create_time DATETIME,update_time DATETIME");
            var h=new Harness(f,UiConfigReleaseMapper.class,UiEventBindingMapper.class);
            int id=0;
            for(String document:new String[]{null,"","   ","{\"serviceId\":\"O'Neil\"}","{\"serviceId\": \"O'Neil\"}","{\"中文\":\"100%\\\\path\"}"}) {
                String key=Integer.toString(++id);
                h.jdbc.update("INSERT INTO ui_config_release(id,config_type,config_id,version,status,snapshot_document) VALUES (?,'FORM','f',1,'ACTIVE',?)",key,document);
                h.jdbc.update("INSERT INTO ui_event_binding(id,owner_type,owner_id,target_type,target_key,event_code,deleted,steps_document) VALUES (?,'FORM','f','FIELD','field','change',0,?)",key,document);
            }
            for(String needle:new String[]{null,"","O'Neil","%","_","\\","中文"}) {
                var expected=h.jdbc.queryForList("SELECT id FROM ui_config_release WHERE status='ACTIVE' AND config_type IN ('FORM','LIST') AND snapshot_document IS NOT NULL AND (snapshot_document LIKE CONCAT('%',?,'%') OR snapshot_document LIKE CONCAT('%',?,'%')) ORDER BY id",String.class,needle,needle);
                assertEquals(expected,h.mapper(UiConfigReleaseMapper.class).findActiveReferenceCandidates(needle,needle).stream().map(row->row.getId()).sorted().toList());
                assertEquals(expected,h.mapper(UiConfigReleaseMapper.class).findExecutableDataSourceReferenceCandidates(needle).stream().map(row->row.getId()).sorted().toList());
                var draft=h.jdbc.queryForList("SELECT id FROM ui_event_binding WHERE deleted=0 AND steps_document IS NOT NULL AND TRIM(steps_document) <> '' AND (steps_document LIKE CONCAT('%',?,'%') OR steps_document LIKE CONCAT('%',?,'%')) ORDER BY id",String.class,needle,needle);
                assertEquals(draft,h.mapper(UiEventBindingMapper.class).findDraftReferenceCandidates(needle,needle).stream().map(row->row.getId()).sorted().toList());
            }
        }
    }

    @Test
    void embedResolvesOnlyActiveSynchronizedUsers() {
        try (var f = new Fixture()) {
            f.table("sys_identity_source_binding", "source_key CHAR(64) PRIMARY KEY, local_id VARCHAR(64), "
                    + "source_code VARCHAR(64), external_id VARCHAR(255), object_type VARCHAR(20), "
                    + "binding_status VARCHAR(20), source_enabled INT, local_allowed INT");
            var h = new Harness(f, EmbedAccessMapper.class);
            String sourceKey = "a".repeat(64);
            h.jdbc.update("INSERT INTO sys_identity_source_binding VALUES (?,'user','source','remote-user','USER','ACTIVE',1,1)", sourceKey);
            var mapper = h.mapper(EmbedAccessMapper.class);
            assertEquals(new EmbedAccessMapper.Person(sourceKey, "user", "source", "remote-user"), mapper.findPerson(sourceKey));
            for (String assignment : List.of("source_enabled=0", "local_allowed=0", "binding_status='DISABLED'", "object_type='ORG'")) {
                h.jdbc.update("UPDATE sys_identity_source_binding SET source_enabled=1,local_allowed=1,binding_status='ACTIVE',object_type='USER'");
                h.jdbc.update("UPDATE sys_identity_source_binding SET " + assignment);
                assertNull(mapper.findPerson(sourceKey), assignment);
            }
        }
    }

    @Test
    void embedListLookupUsesPublishedDefaultOrExactKeyWithinTheEntity() throws ClassNotFoundException {
        try (var f = new Fixture()) {
            f.table("entity_definition", "id BIGINT PRIMARY KEY, entity_code VARCHAR(100), entity_name VARCHAR(100), "
                    + "status VARCHAR(20), deleted INT");
            f.table("entity_list_config", "id VARCHAR(64) PRIMARY KEY, entity_id VARCHAR(64), entity_code VARCHAR(100), "
                    + "list_key VARCHAR(100), list_name VARCHAR(100), active_release_id VARCHAR(64), deleted INT,"
                    + " is_default INT, create_time DATETIME");
            f.table("ui_config_release", "id VARCHAR(64) PRIMARY KEY, config_type VARCHAR(20), config_id VARCHAR(64), "
                    + "version INT, snapshot_document TEXT, content_hash VARCHAR(64)");
            f.table("integration_application", "id VARCHAR(64) PRIMARY KEY, version INT, status VARCHAR(20), expires_at DATETIME");
            f.table("embed_application_setting", "application_id VARCHAR(64) PRIMARY KEY");
            f.table("embed_application_grant", "application_id VARCHAR(64), entity_code VARCHAR(100),"
                    + " status VARCHAR(20), expires_at DATETIME");
            var management = Class.forName("com.workflow.embed.management.infrastructure.persistence.EmbedManagementMapper");
            var h = new Harness(f, EmbedAccessMapper.class, management);
            h.jdbc.update("INSERT INTO entity_definition VALUES (1,'orders','订单','PUBLISHED',0),"
                    + "(2,'invoices','发票','PUBLISHED',0),(3,'draft','草稿','DRAFT',0),"
                    + "(4,'form_only','仅表单','PUBLISHED',0)");
            h.jdbc.update("""
                    INSERT INTO entity_list_config VALUES
                    ('list-live','1','orders','main','普通列表','release',0,0,'2026-01-01'),
                    ('list-default','1','orders','preferred','默认列表','default-release',0,1,'2026-01-02'),
                    ('list-draft','1','orders','draft','草稿列表',NULL,0,1,'2026-01-01'),
                    ('list-mismatched','2','orders','mismatch','错配列表','wrong-release',0,1,'2026-01-01'),
                    ('list-other','2','invoices','other','外部列表','other-release',0,1,'2026-01-01')
                    """);
            h.jdbc.update("""
                    INSERT INTO ui_config_release VALUES
                    ('release','LIST','list-live',1,'{}','main-hash'),
                    ('default-release','LIST','list-default',1,'{}','default-hash'),
                    ('wrong-release','LIST','list-mismatched',1,'{}','wrong-hash'),
                    ('other-release','LIST','list-other',1,'{}','other-hash')
                    """);
            h.jdbc.update("INSERT INTO integration_application VALUES ('app',7,'ACTIVE',NULL)");
            h.jdbc.update("INSERT INTO embed_application_setting VALUES ('app')");
            h.jdbc.update("INSERT INTO embed_application_grant VALUES ('app','orders','ACTIVE',NULL),"
                    + "('app','form_only','ACTIVE',NULL),('app','draft','ACTIVE',NULL)");
            var access = h.mapper(EmbedAccessMapper.class);
            var now = java.time.LocalDateTime.of(2026, 12, 6, 0, 0);
            assertNull(access.publishedEntity("draft"));
            assertEquals(List.of(new EmbedAccessMapper.CatalogGrant("orders", "订单", "preferred", "默认列表"),
                    new EmbedAccessMapper.CatalogGrant("orders", "订单", "main", "普通列表")),
                    access.activeCatalogGrants("app", 7, now, "orders"));
            assertEquals(List.of(new EmbedAccessMapper.CatalogGrant("form_only", "仅表单", null, null)),
                    access.activeCatalogGrants("app", 7, now, "form_only"));
            assertEquals(List.of(), access.activeCatalogGrants("app", 7, now, "invoices"));
            assertEquals(List.of(), access.activeCatalogGrants("app", 6, now, null));
            assertEquals("preferred", embedListKey(h, management, null));
            assertEquals("main", embedListKey(h, management, "main"));
            assertNull(embedListKey(h, management, "draft"));
            assertNull(embedListKey(h, management, "mismatch"));
            assertNull(embedListKey(h, management, "other"));

            h.jdbc.update("UPDATE entity_list_config SET is_default=0 WHERE id='list-default'");
            assertEquals("main", embedListKey(h, management, null));
        }
    }

    private static String embedListKey(Harness h, Class<?> management, String listKey) {
        // 通过 MyBatis 代理调用包级 Mapper，保留生产分页和解析列名的行为。
        var parameters = new HashMap<String, Object>();
        parameters.put("entityCode", "orders");
        parameters.put("listKey", listKey);
        parameters.put("releaseId", null);
        Object row = MapperMethodCalls.call(h.session, management.getName() + ".findListTarget", parameters);
        return row == null ? null : (String) SystemMetaObject.forObject(row).getValue("listKey");
    }

    private static boolean bool(Harness h,Class<?> mapper,String method,Map<String,Object> parameters) {
        return Boolean.TRUE.equals(MapperMethodCalls.call(h.session,mapper.getName()+"."+method,parameters));
    }
    private record Existence(Class<?> mapper,String table,String column,String method,String parameter,boolean filtersDeleted) {}
}

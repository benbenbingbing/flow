package com.workflow.admin.dictionary.api.web;

import com.workflow.core.security.AuthenticatedApi;
import com.workflow.core.security.RequiresPermission;
import com.workflow.admin.dictionary.application.SysDictItemService;
import com.workflow.admin.dictionary.application.SysDictService;
import com.workflow.admin.dictionary.infrastructure.persistence.record.SysDict;
import com.workflow.admin.dictionary.infrastructure.persistence.record.SysDictItem;
import com.workflow.port.embed.runtime.annotation.EmbedDelegatedRuntimeApi;
import org.junit.jupiter.api.Test;
import org.springframework.core.annotation.AnnotatedElementUtils;

import java.lang.reflect.Method;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup;

class SysDictControllerAccessPolicyTest {

    @Test
    void managementApisKeepDictionaryViewPermission() {
        RequiresPermission classPolicy =
                AnnotatedElementUtils.findMergedAnnotation(
                        SysDictController.class,
                        RequiresPermission.class);
        assertNotNull(classPolicy);
        assertArrayEquals(
                new String[]{"system:dictionary:view"},
                classPolicy.value());
    }

    @Test
    void itemTreeByCodeIsLoginOnly() throws Exception {
        Method method = SysDictController.class.getDeclaredMethod(
                "getItemTreeByDictCode", String.class);
        AuthenticatedApi policy = AnnotatedElementUtils.findMergedAnnotation(
                method, AuthenticatedApi.class);
        assertNotNull(policy);
        assertFalse(
                policy.objectAuthorization(),
                "按编码读取字典项树只需登录，不能要求字典管理权限");
        assertNull(AnnotatedElementUtils.findMergedAnnotation(
                method, RequiresPermission.class));
    }

    @Test
    void pickerViewReturnsDisabledTableWithItsItemsAndRetainsLegacyTreeResponse() throws Exception {
        Method method = SysDictController.class.getDeclaredMethod("getPickerDictionary", String.class);
        assertNotNull(AnnotatedElementUtils.findMergedAnnotation(method, AuthenticatedApi.class));
        assertEquals(EmbedDelegatedRuntimeApi.Scope.REFERENCE_READ,
                AnnotatedElementUtils.findMergedAnnotation(method, EmbedDelegatedRuntimeApi.class).value());

        var definitions = mock(SysDictService.class);
        var items = mock(SysDictItemService.class);
        var dictionary = new SysDict();
        dictionary.setId("dict-id");
        dictionary.setStatus("1");
        var item = new SysDictItem();
        item.setItemCode("BOX");
        when(definitions.getByCode("units")).thenReturn(dictionary);
        when(items.getItemTreeByDictId("dict-id")).thenReturn(List.of(item));
        when(items.getItemTreeByDictCode("units")).thenReturn(List.of(item));
        var mvc = standaloneSetup(new SysDictController(definitions, items)).build();
        mvc.perform(get("/api/system/dict/item/tree/code/units"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].itemCode").value("BOX"));
        mvc.perform(get("/api/system/dict/item/tree/code/units").param("view", "picker"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.exists").value(true))
                .andExpect(jsonPath("$.data.enabled").value(false)).andExpect(jsonPath("$.data.items[0].itemCode").value("BOX"));
        mvc.perform(get("/api/system/dict/item/tree/code/missing").param("view", "picker"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.exists").value(false));
    }

    @Test
    void itemTreeByIdStillRequiresDictionaryView() throws Exception {
        Method method = SysDictController.class.getDeclaredMethod(
                "getItemTreeByDictId", String.class);
        assertNull(AnnotatedElementUtils.findMergedAnnotation(
                method, AuthenticatedApi.class));
        RequiresPermission policy = AnnotatedElementUtils.findMergedAnnotation(
                SysDictController.class, RequiresPermission.class);
        assertNotNull(policy);
        assertArrayEquals(
                new String[]{"system:dictionary:view"},
                policy.value());
    }

    @Test
    void boundDictionaryDefinitionByCodeKeepsManagementReadPermission() throws Exception {
        Method method = SysDictController.class.getDeclaredMethod("getByCode", String.class);
        assertNull(AnnotatedElementUtils.findMergedAnnotation(method, AuthenticatedApi.class));
        assertNull(AnnotatedElementUtils.findMergedAnnotation(method, RequiresPermission.class));
        // 无方法级覆盖时沿用类上的 dictionary:view，不能把后台定义查询开放给普通运行时。
        assertNotNull(AnnotatedElementUtils.findMergedAnnotation(SysDictController.class, RequiresPermission.class));
    }
}

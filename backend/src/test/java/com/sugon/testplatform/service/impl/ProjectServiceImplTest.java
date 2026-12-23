package com.sugon.testplatform.service.impl;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.metadata.TableInfoHelper;
import com.sugon.testplatform.common.BizException;
import com.sugon.testplatform.entity.TestProject;
import com.sugon.testplatform.entity.TestReport;
import com.sugon.testplatform.mapper.SysUserMapper;
import com.sugon.testplatform.mapper.TestApplicationMapper;
import com.sugon.testplatform.mapper.TestProgressMapper;
import com.sugon.testplatform.mapper.TestProjectMapper;
import com.sugon.testplatform.mapper.TestReportMapper;
import com.sugon.testplatform.mapper.TestStageMapper;
import com.sugon.testplatform.security.LoginUser;
import com.sugon.testplatform.security.PresalesScope;
import com.sugon.testplatform.security.UserContext;
import com.sugon.testplatform.service.ReportService;
import com.sugon.testplatform.service.ResourceService;
import org.apache.ibatis.builder.MapperBuilderAssistant;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class ProjectServiceImplTest {
    private final TestProjectMapper projectMapper = mock(TestProjectMapper.class);
    private final TestReportMapper reportMapper = mock(TestReportMapper.class);
    private final ResourceService resourceService = mock(ResourceService.class);
    private final ProjectServiceImpl service = new ProjectServiceImpl(
            projectMapper, mock(TestProgressMapper.class), reportMapper, mock(TestApplicationMapper.class),
            mock(ReportService.class), resourceService, mock(SysUserMapper.class),
            mock(PresalesScope.class), mock(TestStageMapper.class));
    private TestProject project;

    @BeforeEach
    void setUp() {
        TableInfoHelper.initTableInfo(new MapperBuilderAssistant(new MybatisConfiguration(), ""), TestReport.class);
        LoginUser user = new LoginUser();
        user.setUserId(7L);
        user.setRealName("测试人员");
        user.setRoles(List.of("TESTER"));
        UserContext.set(user);
        project = new TestProject();
        project.setId(1L);
        project.setTesterIds("7,8");
        project.setStatus("IN_PROGRESS");
        project.setTestConclusion("测试通过");
        when(projectMapper.selectById(1L)).thenReturn(project);
    }

    @AfterEach
    void tearDown() {
        UserContext.clear();
    }

    @Test
    void completionRejectsBlankConclusion() {
        project.setTestConclusion("  \n");
        BizException error = assertThrows(BizException.class, () -> service.updateStatus(1L, "COMPLETED"));
        assertEquals("完成测试项目前必须填写测试结论", error.getMessage());
        verify(reportMapper, never()).selectCount(any());
        verify(projectMapper, never()).updateById(any(TestProject.class));
        verifyNoInteractions(resourceService);
    }

    @Test
    void completionRejectsMissingReport() {
        when(reportMapper.selectCount(any())).thenReturn(0L);
        BizException error = assertThrows(BizException.class, () -> service.updateStatus(1L, "COMPLETED"));
        assertEquals("完成测试项目前必须上传至少一份测试报告", error.getMessage());
        verify(projectMapper, never()).updateById(any(TestProject.class));
        verifyNoInteractions(resourceService);
    }

    @Test
    void completionSucceedsWithConclusionAndReport() {
        when(reportMapper.selectCount(any())).thenReturn(1L);
        when(resourceService.recycleByProject(1L)).thenReturn(2);
        service.updateStatus(1L, "COMPLETED");
        ArgumentCaptor<TestProject> updated = ArgumentCaptor.forClass(TestProject.class);
        verify(projectMapper).updateById(updated.capture());
        assertEquals(1L, updated.getValue().getId());
        assertEquals("COMPLETED", updated.getValue().getStatus());
        verify(resourceService).recycleByProject(1L);
    }

    @Test
    void genericUpdateCannotBypassCompletionRequirements() {
        project.setTestConclusion(null);
        TestProject update = new TestProject();
        update.setId(1L);
        update.setStatus("COMPLETED");
        BizException error = assertThrows(BizException.class, () -> service.update(update));
        assertEquals("完成测试项目前必须填写测试结论", error.getMessage());
        verify(projectMapper, never()).updateById(any(TestProject.class));
    }

    @Test
    void genericUpdateUsesSubmittedConclusionForCompletionCheck() {
        project.setTestConclusion(null);
        when(reportMapper.selectCount(any())).thenReturn(1L);
        TestProject update = new TestProject();
        update.setId(1L);
        update.setStatus("COMPLETED");
        update.setTestConclusion("复核后通过");
        service.update(update);
        verify(projectMapper).updateById(update);
    }

    @Test
    void otherStatusChangesKeepExistingBehavior() {
        project.setTestConclusion(null);
        service.updateStatus(1L, "PAUSED");
        verify(reportMapper, never()).selectCount(any());
        verify(projectMapper).updateById(any(TestProject.class));
        verifyNoInteractions(resourceService);
    }

    @Test
    void closeRejectsBlankReason() {
        BizException error = assertThrows(BizException.class, () -> service.closeProject(1L, " \n "));
        assertEquals("关闭项目前必须填写关闭理由", error.getMessage());
        verify(projectMapper, never()).updateById(any(TestProject.class));
        verifyNoInteractions(resourceService);
    }

    @Test
    void closeRejectsCompletedProject() {
        project.setStatus("COMPLETED");
        BizException error = assertThrows(BizException.class, () -> service.closeProject(1L, "客户取消测试"));
        assertEquals("已完成项目不能关闭", error.getMessage());
        verify(projectMapper, never()).updateById(any(TestProject.class));
        verifyNoInteractions(resourceService);
    }

    @Test
    void closeSucceedsAndRecordsAuditFields() {
        when(resourceService.recycleByProject(1L)).thenReturn(1);
        service.closeProject(1L, "  客户取消后续测试  ");
        ArgumentCaptor<TestProject> updated = ArgumentCaptor.forClass(TestProject.class);
        verify(projectMapper).updateById(updated.capture());
        assertEquals("CLOSED", updated.getValue().getStatus());
        assertEquals("客户取消后续测试", updated.getValue().getCloseReason());
        assertEquals(7L, updated.getValue().getCloseBy());
        assertEquals("测试人员", updated.getValue().getCloseByName());
        assertNotNull(updated.getValue().getCloseTime());
        verify(resourceService).recycleByProject(1L);
    }

    @Test
    void closedProjectCannotChangeStatus() {
        project.setStatus("CLOSED");
        BizException error = assertThrows(BizException.class, () -> service.updateStatus(1L, "IN_PROGRESS"));
        assertEquals("项目已关闭，请通过重新启动功能恢复测试", error.getMessage());
        verify(projectMapper, never()).updateById(any(TestProject.class));
        verifyNoInteractions(resourceService);
    }

    @Test
    void genericUpdateCannotBypassCloseReason() {
        TestProject update = new TestProject();
        update.setId(1L);
        update.setStatus("CLOSED");
        BizException error = assertThrows(BizException.class, () -> service.update(update));
        assertEquals("请通过关闭项目功能填写关闭理由", error.getMessage());
        verify(projectMapper, never()).updateById(any(TestProject.class));
        verifyNoInteractions(resourceService);
    }

    @Test
    void closedProjectCannotEditTestingContent() {
        project.setStatus("CLOSED");
        assertFalse(service.canEditProgress(1L));
    }

    @Test
    void closedProjectCanEditBasicInfoWithoutChangingCloseAudit() {
        project.setStatus("CLOSED");
        project.setCloseReason("客户暂停测试");
        project.setCloseBy(3L);
        project.setCloseByName("原关闭人");
        java.time.LocalDateTime closeTime = java.time.LocalDateTime.of(2026, 12, 23, 16, 0);
        project.setCloseTime(closeTime);
        TestProject update = new TestProject();
        update.setId(1L);
        update.setStatus("CLOSED");
        update.setProjectName("修改后的项目名称");
        update.setCloseReason("试图篡改关闭理由");

        service.update(update);

        assertEquals("修改后的项目名称", update.getProjectName());
        assertEquals("客户暂停测试", update.getCloseReason());
        assertEquals(3L, update.getCloseBy());
        assertEquals("原关闭人", update.getCloseByName());
        assertEquals(closeTime, update.getCloseTime());
        verify(projectMapper).updateById(update);
        verifyNoInteractions(resourceService);
    }

    @Test
    void closedProjectCannotRestartThroughGenericUpdate() {
        project.setStatus("CLOSED");
        TestProject update = new TestProject();
        update.setId(1L);
        update.setStatus("IN_PROGRESS");

        BizException error = assertThrows(BizException.class, () -> service.update(update));

        assertEquals("项目已关闭，请通过重新启动功能恢复测试", error.getMessage());
        verify(projectMapper, never()).updateById(any(TestProject.class));
    }

    @Test
    void restartChangesClosedProjectToInProgress() {
        project.setStatus("CLOSED");

        service.restartProject(1L);

        ArgumentCaptor<TestProject> updated = ArgumentCaptor.forClass(TestProject.class);
        verify(projectMapper).updateById(updated.capture());
        assertEquals(1L, updated.getValue().getId());
        assertEquals("IN_PROGRESS", updated.getValue().getStatus());
        verifyNoInteractions(resourceService);
    }

    @Test
    void restartRejectsProjectThatIsNotClosed() {
        BizException error = assertThrows(BizException.class, () -> service.restartProject(1L));
        assertEquals("只有已关闭的项目可以重新启动", error.getMessage());
        verify(projectMapper, never()).updateById(any(TestProject.class));
    }

    @Test
    void restartRequiresAdminOrAssignedTester() {
        project.setStatus("CLOSED");
        project.setTesterIds("8");

        BizException error = assertThrows(BizException.class, () -> service.restartProject(1L));

        assertEquals("只有管理员或被分配的FAE测试人员才能操作测试状态", error.getMessage());
        verify(projectMapper, never()).updateById(any(TestProject.class));
    }

    @Test
    void closedPermissionsAllowEditAndRestartButNotTestingContent() {
        project.setStatus("CLOSED");

        java.util.Map<String, Boolean> permissions = service.calcPermissions(project);

        assertTrue(permissions.get("edit"));
        assertTrue(permissions.get("restart"));
        assertFalse(permissions.get("editProgress"));
        assertFalse(permissions.get("close"));
        assertFalse(permissions.get("startTest"));
    }
}

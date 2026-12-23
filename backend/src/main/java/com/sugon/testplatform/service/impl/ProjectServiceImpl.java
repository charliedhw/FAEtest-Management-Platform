package com.sugon.testplatform.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.sugon.testplatform.common.BizException;
import com.sugon.testplatform.common.PageResult;
import com.sugon.testplatform.entity.TestApplication;
import com.sugon.testplatform.entity.TestProgress;
import com.sugon.testplatform.entity.TestProject;
import com.sugon.testplatform.entity.TestReport;
import com.sugon.testplatform.mapper.TestApplicationMapper;
import com.sugon.testplatform.mapper.TestProgressMapper;
import com.sugon.testplatform.mapper.TestProjectMapper;
import com.sugon.testplatform.mapper.TestReportMapper;
import com.sugon.testplatform.mapper.TestStageMapper;
import com.sugon.testplatform.mapper.SysUserMapper;
import com.sugon.testplatform.security.PresalesScope;
import com.sugon.testplatform.security.UserContext;
import com.sugon.testplatform.service.ProjectService;
import com.sugon.testplatform.service.ReportService;
import com.sugon.testplatform.service.ResourceService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
public class ProjectServiceImpl implements ProjectService {
    private final TestProjectMapper projectMapper;
    private final TestProgressMapper progressMapper;
    private final TestReportMapper reportMapper;
    private final TestApplicationMapper applicationMapper;
    private final ReportService reportService;
    private final ResourceService resourceService;
    private final SysUserMapper sysUserMapper;
    private final PresalesScope presalesScope;
    private final TestStageMapper stageMapper;

    public ProjectServiceImpl(TestProjectMapper projectMapper, TestProgressMapper progressMapper,
                              TestReportMapper reportMapper, TestApplicationMapper applicationMapper,
                              ReportService reportService, @Lazy ResourceService resourceService,
                              SysUserMapper sysUserMapper, PresalesScope presalesScope, TestStageMapper stageMapper) {
        this.projectMapper = projectMapper;
        this.progressMapper = progressMapper;
        this.reportMapper = reportMapper;
        this.applicationMapper = applicationMapper;
        this.reportService = reportService;
        this.resourceService = resourceService;
        this.sysUserMapper = sysUserMapper;
        this.presalesScope = presalesScope;
        this.stageMapper = stageMapper;
    }

    @Override
    public PageResult<TestProject> page(int pageNum, int pageSize, Map<String, Object> params) {
        Page<TestProject> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<TestProject> qw = buildQuery(params);
        applyProjectDataScope(qw);
        qw.orderByDesc(TestProject::getUpdateTime);
        Page<TestProject> result = projectMapper.selectPage(page, qw);
        return new PageResult<>(result.getTotal(), result.getRecords());
    }

    /**
     * 项目数据权限
     * 审批组(APPROVER)/领导(LEADER)/管理员(ADMIN)/资源管理员: 全部
     * 售前(PRESALES): presales_id是自己 或 自己创建
     * 销售(SALES): sales_id是自己
     * 测试(TESTER): tester_ids包含自己
     * 其他: 自己创建
     */
    @Override
    public void applyDataScope(LambdaQueryWrapper<TestProject> qw) {
        applyProjectDataScope(qw);
    }

    /**
     * QueryWrapper 版本的数据范围（统计分组查询使用）。
     * 规则与 applyProjectDataScope 完全一致，使用原始列名；修改规则时两处必须同步。
     */
    @Override
    public void applyDataScope(com.baomidou.mybatisplus.core.conditions.query.QueryWrapper<TestProject> qw) {
        java.util.List<String> roles = UserContext.getRoles();
        Long uid = UserContext.getUserId();
        if (uid == null) {
            qw.eq("id", -1);
            return;
        }
        if (isSeeAll(roles)) return;
        java.util.List<Long> ledMemberIds = roles.contains("PRESALES") ? presalesScope.memberIdsOfLedGroups(uid) : java.util.List.of();
        qw.and(w -> {
            if (roles.contains("PRESALES")) {
                w.eq("presales_id", uid).or();
                if (!ledMemberIds.isEmpty()) {
                    w.in("presales_id", ledMemberIds).or();
                    w.in("create_by", ledMemberIds).or();
                }
            }
            if (roles.contains("SALES")) {
                w.eq("sales_id", uid).or();
            }
            if (roles.contains("TESTER")) {
                w.apply("(tester_ids = {0} OR tester_ids LIKE CONCAT({0},',%') OR tester_ids LIKE CONCAT('%,',{0}) OR tester_ids LIKE CONCAT('%,',{0},',%'))", uid.toString()).or();
            }
            w.eq("create_by", uid);
        });
    }

    private boolean isSeeAll(java.util.List<String> roles) {
        return roles.contains("ADMIN") || roles.contains("APPROVER")
                || roles.contains("LEADER") || roles.contains("RESOURCE_ADMIN")
                || roles.contains("FAE_LEADER") || roles.contains("PRESALES_LEADER");
    }

    private void applyProjectDataScope(LambdaQueryWrapper<TestProject> qw) {
        java.util.List<String> roles = com.sugon.testplatform.security.UserContext.getRoles();
        Long uid = com.sugon.testplatform.security.UserContext.getUserId();
        if (uid == null) {
            qw.eq(TestProject::getId, -1);
            return;
        }
        boolean seeAll = isSeeAll(roles);
        if (seeAll) return;

        // 售前区域组组长：可见本组组员关联的项目
        java.util.List<Long> ledMemberIds = roles.contains("PRESALES") ? presalesScope.memberIdsOfLedGroups(uid) : java.util.List.of();
        qw.and(w -> {
            if (roles.contains("PRESALES")) {
                w.eq(TestProject::getPresalesId, uid).or();
                if (!ledMemberIds.isEmpty()) {
                    w.in(TestProject::getPresalesId, ledMemberIds).or();
                    w.in(TestProject::getCreateBy, ledMemberIds).or();
                }
            }
            if (roles.contains("SALES")) {
                w.eq(TestProject::getSalesId, uid).or();
            }
            if (roles.contains("TESTER")) {
                // tester_ids逗号分隔，用4种位置精确匹配uid
                String u = uid.toString();
                w.apply("(tester_ids = {0} OR tester_ids LIKE CONCAT({0},',%') OR tester_ids LIKE CONCAT('%,',{0}) OR tester_ids LIKE CONCAT('%,',{0},',%'))", u).or();
            }
            w.eq(TestProject::getCreateBy, uid);
        });
    }

    private LambdaQueryWrapper<TestProject> buildQuery(Map<String, Object> params) {
        LambdaQueryWrapper<TestProject> qw = new LambdaQueryWrapper<>();
        if (params == null) return qw;
        Object status = params.get("status");
        if (status != null && StringUtils.hasText(status.toString())) {
            qw.eq(TestProject::getStatus, status);
        }
        Object region = params.get("region");
        if (region != null && StringUtils.hasText(region.toString())) {
            qw.eq(TestProject::getRegion, region);
        }
        Object testType = params.get("testType");
        if (testType != null && StringUtils.hasText(testType.toString())) {
            qw.like(TestProject::getTestType, testType);
        }
        // 测试人员(姓名模糊)
        Object tester = params.get("tester");
        if (tester != null && StringUtils.hasText(tester.toString())) {
            qw.like(TestProject::getTesterNames, tester);
        }
        // 测试设备
        Object deviceType = params.get("deviceType");
        if (deviceType != null && StringUtils.hasText(deviceType.toString())) {
            qw.like(TestProject::getDeviceType, deviceType);
        }
        // 测试周期分段: LE7(<=7天) / 8-15 / 16-30 / 31-90 / GT90(>90天)
        Object period = params.get("period");
        if (period != null && StringUtils.hasText(period.toString())) {
            String p = period.toString();
            qw.isNotNull(TestProject::getTestStartTime).isNotNull(TestProject::getTestEndTime);
            String dayExpr = "DATEDIFF(test_end_time, test_start_time)";
            switch (p) {
                case "LE7" -> qw.apply(dayExpr + " <= 7");
                case "8-15" -> qw.apply(dayExpr + " BETWEEN 8 AND 15");
                case "16-30" -> qw.apply(dayExpr + " BETWEEN 16 AND 30");
                case "31-90" -> qw.apply(dayExpr + " BETWEEN 31 AND 90");
                case "GT90" -> qw.apply(dayExpr + " > 90");
                default -> { }
            }
        }
        // 测试开始时间范围(自定义)
        Object startFrom = params.get("testStartFrom");
        if (startFrom != null && StringUtils.hasText(startFrom.toString())) {
            qw.ge(TestProject::getTestStartTime, startFrom);
        }
        Object startTo = params.get("testStartTo");
        if (startTo != null && StringUtils.hasText(startTo.toString())) {
            qw.le(TestProject::getTestStartTime, startTo);
        }
        Object keyword = params.get("keyword");
        if (keyword != null && StringUtils.hasText(keyword.toString())) {
            qw.and(w -> w.like(TestProject::getProjectName, keyword)
                    .or().like(TestProject::getCustomerName, keyword)
                    .or().like(TestProject::getProjectNo, keyword)
                    .or().like(TestProject::getSpmNo, keyword));
        }
        Object salesId = params.get("salesId");
        if (salesId != null) qw.eq(TestProject::getSalesId, salesId);
        Object presalesId = params.get("presalesId");
        if (presalesId != null) qw.eq(TestProject::getPresalesId, presalesId);
        Object isKey = params.get("isKeyProject");
        if (isKey != null && StringUtils.hasText(isKey.toString())) {
            qw.eq(TestProject::getIsKeyProject, Integer.valueOf(isKey.toString()));
        }
        Object bidStatus = params.get("bidStatus");
        if (bidStatus != null && StringUtils.hasText(bidStatus.toString())) {
            qw.eq(TestProject::getBidStatus, bidStatus);
        }
        Object bizType = params.get("bizType");
        if (bizType != null && StringUtils.hasText(bizType.toString())) {
            qw.eq(TestProject::getBizType, bizType);
        }
        return qw;
    }

    @Override
    public TestProject detail(Long id) {
        TestProject project = projectMapper.selectById(id);
        if (project != null) {
            checkProjectVisible(project);
            project.setPermissions(calcPermissions(project));
        }
        return project;
    }

    /**
     * 计算当前用户对该项目的操作权限
     * startTest(开始测试): 管理员 + 被分配的FAE测试人员
     * updateBid(更新中标): 所有人
     * setKey(设为重点): 管理员 + 测试审批组
     * editProgress(填进展/传报告): 被分配的FAE测试人员 + 管理员
     */
    public java.util.Map<String, Boolean> calcPermissions(TestProject project) {
        java.util.List<String> roles = UserContext.getRoles();
        Long uid = UserContext.getUserId();
        boolean isAdmin = roles.contains("ADMIN");
        boolean isApprover = roles.contains("APPROVER");
        boolean isAssignedTester = isAssignedTester(project, uid);
        boolean isClosed = "CLOSED".equals(project.getStatus());
        boolean canOperateStatus = isAdmin || isAssignedTester;

        java.util.Map<String, Boolean> perm = new java.util.HashMap<>();
        perm.put("startTest", canOperateStatus && !isClosed);
        perm.put("updateBid", true);
        perm.put("setKey", !isClosed && (isAdmin || isApprover));
        perm.put("edit", canOperateStatus);
        perm.put("editProgress", canOperateStatus && !isClosed);
        perm.put("close", canOperateStatus && !isClosed && !"COMPLETED".equals(project.getStatus()));
        perm.put("restart", canOperateStatus && isClosed);
        boolean canDelete = isAdmin || roles.contains("RESOURCE_ADMIN") || roles.contains("FAE_LEADER")
                || ("CLOSED".equals(project.getStatus()) && uid != null && uid.equals(project.getCreateBy()));
        perm.put("delete", canDelete);
        return perm;
    }

    /**
     * 当前用户是否是被分配到该项目的测试人员
     */
    private boolean isAssignedTester(TestProject project, Long uid) {
        if (uid == null || project.getTesterIds() == null || project.getTesterIds().isEmpty()) {
            return false;
        }
        String uidStr = uid.toString();
        for (String tid : project.getTesterIds().split(",")) {
            if (uidStr.equals(tid.trim())) return true;
        }
        return false;
    }

    /**
     * 校验当前用户是否有开始测试/改状态权限
     */
    public void checkStartTestPermission(Long id) {
        requireStatusOperationProject(id);
    }

    private TestProject requireStatusOperationProject(Long id) {
        TestProject project = projectMapper.selectById(id);
        if (project == null) throw new BizException("项目不存在");
        boolean allowed = UserContext.getRoles().contains("ADMIN")
                || isAssignedTester(project, UserContext.getUserId());
        if (!allowed) {
            throw new BizException("只有管理员或被分配的FAE测试人员才能操作测试状态");
        }
        return project;
    }

    private void checkCompletionRequirements(Long projectId, String testConclusion) {
        if (!StringUtils.hasText(testConclusion)) {
            throw new BizException("完成测试项目前必须填写测试结论");
        }
        Long reportCount = reportMapper.selectCount(new LambdaQueryWrapper<TestReport>()
                .eq(TestReport::getProjectId, projectId));
        if (reportCount == null || reportCount == 0) {
            throw new BizException("完成测试项目前必须上传至少一份测试报告");
        }
    }

    /**
     * 校验设为重点权限
     */
    public void checkSetKeyPermission() {
        java.util.List<String> roles = UserContext.getRoles();
        if (!roles.contains("ADMIN") && !roles.contains("APPROVER")) {
            throw new BizException("只有管理员或测试审批组才能设置重点项目");
        }
    }

    /**
     * 校验当前用户是否有权查看该项目（与列表数据范围一致），无权抛异常
     */
    public void checkProjectVisible(TestProject p) {
        if (com.sugon.testplatform.security.DataScopeHelper.seeAll()) return;
        Long uid = UserContext.requireUserId();
        boolean visible = uid.equals(p.getCreateBy()) || uid.equals(p.getSalesId())
                || uid.equals(p.getPresalesId()) || isAssignedTester(p, uid);
        if (!visible && isLedMemberProject(p, uid)) visible = true;
        if (!visible) throw new BizException("无权查看该项目");
    }

    /** 售前区域组组长可见本组组员关联的项目 */
    private boolean isLedMemberProject(TestProject p, Long uid) {
        if (uid == null) return false;
        java.util.List<Long> memberIds = presalesScope.memberIdsOfLedGroups(uid);
        if (memberIds.isEmpty()) return false;
        return memberIds.contains(p.getPresalesId()) || memberIds.contains(p.getCreateBy());
    }

    /**
     * 当前用户是否有权查看该项目（数据范围）
     */
    @Override
    public boolean canView(Long projectId) {
        TestProject p = projectMapper.selectById(projectId);
        if (p == null) return false;
        if (com.sugon.testplatform.security.DataScopeHelper.seeAll()) return true;
        Long uid = UserContext.getUserId();
        if (uid == null) return false;
        boolean visible = uid.equals(p.getCreateBy()) || uid.equals(p.getSalesId())
                || uid.equals(p.getPresalesId()) || isAssignedTester(p, uid);
        if (!visible) visible = isLedMemberProject(p, uid);
        return visible;
    }

    /**
     * 当前用户是否能编辑该项目进展/上传报告(管理员+被分配FAE测试)
     */
    @Override
    public boolean canEditProgress(Long projectId) {
        TestProject project = projectMapper.selectById(projectId);
        if (project == null || "CLOSED".equals(project.getStatus())) return false;
        java.util.List<String> roles = UserContext.getRoles();
        if (roles.contains("ADMIN")) return true;
        return isAssignedTester(project, UserContext.getUserId());
    }

    @Override
    public void update(TestProject project) {
        if (project.getId() == null) throw new BizException("项目ID不能为空");
        TestProject old = projectMapper.selectById(project.getId());
        if (old == null) throw new BizException("项目不存在");
        // 编辑权限：管理员或被分配的测试人员
        boolean allowed = UserContext.getRoles().contains("ADMIN")
                || isAssignedTester(old, UserContext.getUserId());
        if (!allowed) {
            throw new BizException("只有管理员或被分配的测试人员才能编辑项目");
        }
        boolean wasClosed = "CLOSED".equals(old.getStatus());
        if (wasClosed && project.getStatus() != null && !"CLOSED".equals(project.getStatus())) {
            throw new BizException("项目已关闭，请通过重新启动功能恢复测试");
        }
        if (!wasClosed && "CLOSED".equals(project.getStatus())) {
            throw new BizException("请通过关闭项目功能填写关闭理由");
        }
        if (wasClosed) {
            // 已关闭项目仅开放基本信息编辑，状态及关闭审计信息须通过专用功能维护
            project.setStatus("CLOSED");
            project.setCloseReason(old.getCloseReason());
            project.setCloseBy(old.getCloseBy());
            project.setCloseByName(old.getCloseByName());
            project.setCloseTime(old.getCloseTime());
        }
        // 通用编辑接口也允许携带状态，完成项目时不能绕过结论和报告校验
        if ("COMPLETED".equals(project.getStatus()) && !"COMPLETED".equals(old.getStatus())) {
            String conclusion = project.getTestConclusion() == null
                    ? old.getTestConclusion() : project.getTestConclusion();
            checkCompletionRequirements(project.getId(), conclusion);
        }
        // 如果变更了"是否重点"字段,校验权限(管理员+测试审批组)
        if (project.getIsKeyProject() != null
                && !project.getIsKeyProject().equals(old.getIsKeyProject())) {
            checkSetKeyPermission();
        }
        // 测试人员以 testerIds 为准：变更时按id解析姓名同步 testerNames，保证与FAE组人员关联
        if (StringUtils.hasText(project.getTesterIds())) {
            List<Long> ids = java.util.Arrays.stream(project.getTesterIds().split(","))
                    .map(String::trim).filter(s -> !s.isEmpty())
                    .map(s -> { try { return Long.valueOf(s); } catch (NumberFormatException e) { return null; } })
                    .filter(java.util.Objects::nonNull).collect(java.util.stream.Collectors.toList());
            if (!ids.isEmpty()) {
                String names = sysUserMapper.selectBatchIds(ids).stream()
                        .map(com.sugon.testplatform.entity.SysUser::getRealName)
                        .collect(java.util.stream.Collectors.joining("/"));
                project.setTesterNames(names);
            }
        }
        projectMapper.updateById(project);
    }

    @Override
    public void updateStatus(Long id, String status) {
        // 开始/暂停/恢复/完成 等状态操作需要权限
        TestProject current = requireStatusOperationProject(id);
        if ("CLOSED".equals(current.getStatus())) {
            throw new BizException("项目已关闭，请通过重新启动功能恢复测试");
        }
        if ("CLOSED".equals(status)) {
            throw new BizException("请通过关闭项目功能填写关闭理由");
        }
        if ("COMPLETED".equals(status)) {
            checkCompletionRequirements(id, current.getTestConclusion());
        }
        TestProject p = new TestProject();
        p.setId(id);
        p.setStatus(status);
        projectMapper.updateById(p);
        // 项目完成时自动回收名下借用的资源
        if ("COMPLETED".equals(status)) {
            int recycled = resourceService.recycleByProject(id);
            if (recycled > 0) {
                log.info("项目[{}]完成,自动回收资源 {} 个", id, recycled);
            }
        }
    }

    @Override
    @Transactional
    public void closeProject(Long id, String closeReason) {
        TestProject current = requireStatusOperationProject(id);
        if ("CLOSED".equals(current.getStatus())) {
            throw new BizException("项目已关闭，请勿重复操作");
        }
        if ("COMPLETED".equals(current.getStatus())) {
            throw new BizException("已完成项目不能关闭");
        }
        if (!java.util.Set.of("NOT_START", "IN_PROGRESS", "PAUSED").contains(current.getStatus())) {
            throw new BizException("只有未开始、进行中或暂停的项目可以关闭");
        }
        if (!StringUtils.hasText(closeReason)) {
            throw new BizException("关闭项目前必须填写关闭理由");
        }
        String reason = closeReason.trim();
        if (reason.length() > 500) {
            throw new BizException("关闭理由不能超过500个字符");
        }

        TestProject p = new TestProject();
        p.setId(id);
        p.setStatus("CLOSED");
        p.setCloseReason(reason);
        p.setCloseBy(UserContext.requireUserId());
        p.setCloseByName(UserContext.getRealName());
        p.setCloseTime(java.time.LocalDateTime.now());
        projectMapper.updateById(p);

        int recycled = resourceService.recycleByProject(id);
        if (recycled > 0) {
            log.info("项目[{}]关闭,自动回收资源 {} 个", id, recycled);
        }
    }

    @Override
    public void restartProject(Long id) {
        TestProject current = requireStatusOperationProject(id);
        if (!"CLOSED".equals(current.getStatus())) {
            throw new BizException("只有已关闭的项目可以重新启动");
        }
        TestProject p = new TestProject();
        p.setId(id);
        p.setStatus("IN_PROGRESS");
        projectMapper.updateById(p);
        log.info("项目[{}]由用户[{}]重新启动，恢复为进行中", id, UserContext.requireUserId());
    }

    @Override
    public void updateBid(Long id, String bidStatus, BigDecimal bidAmount) {
        TestProject p = new TestProject();
        p.setId(id);
        p.setBidStatus(bidStatus);
        p.setBidAmount(bidAmount);
        projectMapper.updateById(p);
    }

    @Override
    @Transactional
    public void delete(Long id) {
        TestProject project = projectMapper.selectById(id);
        if (project == null) throw new BizException("项目不存在");
        // 管理员/资源管理员/FAE负责人可删除任意项目；已关闭(撤回)项目允许创建人删除
        java.util.List<String> roles = UserContext.getRoles();
        Long uid = UserContext.getUserId();
        boolean canDelete = roles.contains("ADMIN") || roles.contains("RESOURCE_ADMIN") || roles.contains("FAE_LEADER");
        if (!canDelete && "CLOSED".equals(project.getStatus()) && uid != null && uid.equals(project.getCreateBy())) {
            canDelete = true;
        }
        if (!canDelete) {
            throw new BizException("无权限删除项目，请联系管理员");
        }

        // 回收该项目名下借用中的资源（避免资源永久占用）
        resourceService.recycleByProject(id);
        // 级联删除进展
        progressMapper.delete(new LambdaQueryWrapper<TestProgress>().eq(TestProgress::getProjectId, id));
        // 级联删除阶段任务
        stageMapper.delete(new LambdaQueryWrapper<com.sugon.testplatform.entity.TestStage>()
                .eq(com.sugon.testplatform.entity.TestStage::getProjectId, id));
        // 级联删除报告(含MinIO文件，内部路径不再重复鉴权——本方法入口已鉴权)
        reportService.deleteByProject(id);
        // 解除申请单关联(用实体UpdateWrapper显式set null)
        com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<TestApplication> uw =
                new com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper<>();
        uw.eq(TestApplication::getProjectId, id).set(TestApplication::getProjectId, null);
        applicationMapper.update(null, uw);
        // 删除项目
        projectMapper.deleteById(id);
    }
}

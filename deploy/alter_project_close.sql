-- 项目关闭功能：关闭表示项目未测试完成，后续不再测试
-- 历史 CLOSED 数据保持原样，不虚构关闭理由或关闭人
USE test_platform;

ALTER TABLE test_project
  ADD COLUMN close_reason VARCHAR(500) NULL COMMENT '关闭理由(未测试完成，后续不再测试)' AFTER status,
  ADD COLUMN close_by BIGINT NULL COMMENT '关闭人id' AFTER close_reason,
  ADD COLUMN close_by_name VARCHAR(50) NULL COMMENT '关闭人姓名' AFTER close_by,
  ADD COLUMN close_time DATETIME NULL COMMENT '关闭时间' AFTER close_by_name;

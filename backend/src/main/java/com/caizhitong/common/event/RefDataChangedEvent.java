package com.caizhitong.common.event;

/**
 * 基础资料(项目/学期等)变更事件。各模块的本地只读缓存监听后失效, 使变更立即生效。
 *
 * @param type PROJECT / SEMESTER
 */
public record RefDataChangedEvent(String type) {
}

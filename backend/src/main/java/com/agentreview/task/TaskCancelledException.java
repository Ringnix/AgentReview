package com.agentreview.task;

/**
 * 任务被用户取消时抛出。执行器捕获后安静停止，不覆盖 CANCELLED 状态。
 */
public class TaskCancelledException extends RuntimeException {

    public TaskCancelledException(Long taskId) {
        super("任务已取消 taskId=" + taskId);
    }
}

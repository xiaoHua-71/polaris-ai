package com.xiaohua.polaris.tool;

import java.util.function.Supplier;

import com.xiaohua.polaris.observability.ToolUsageRecorder;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;
import org.springframework.util.Assert;

public final class ObservedToolCallback implements ToolCallback {

    private final ToolCallback delegate;
    private final ToolUsageRecorder recorder;
    private final String toolName;

    public ObservedToolCallback(ToolCallback delegate, ToolUsageRecorder recorder) {
        Assert.notNull(delegate, "delegate 不能为空");
        Assert.notNull(recorder, "recorder 不能为空");
        this.delegate = delegate;
        this.recorder = recorder;
        ToolDefinition definition = delegate.getToolDefinition();
        this.toolName = definition == null ? "-" : definition.name();
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return delegate.getToolDefinition();
    }

    @Override
    public ToolMetadata getToolMetadata() {
        return delegate.getToolMetadata();
    }

    @Override
    public String call(String toolInput) {
        return observe(() -> delegate.call(toolInput));
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        return observe(() -> delegate.call(toolInput, toolContext));
    }

    private String observe(Supplier<String> action) {
        long start = System.nanoTime();
        try {
            String result = action.get();
            recorder.record(toolName, "SUCCESS", elapsedMillis(start),
                    result == null ? 0 : result.length(), null);
            return result;
        }
        catch (RuntimeException error) {
            recorder.record(toolName, "ERROR", elapsedMillis(start), 0,
                    error.getClass().getSimpleName());
            throw error;
        }
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }
}

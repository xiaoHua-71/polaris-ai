package com.xiaohua.polaris.observability;

import org.springframework.http.HttpStatus;
import org.springframework.util.StringUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/usage")
public class ConversationUsageController {

    private static final int MAX_CONVERSATION_ID_LENGTH = 64;

    private final ConversationUsageRepository repository;

    public ConversationUsageController(ConversationUsageRepository repository) {
        this.repository = repository;
    }

    @GetMapping("/conversation/{conversationId}")
    public ConversationUsage conversation(@PathVariable String conversationId) {
        if (!StringUtils.hasText(conversationId) || conversationId.length() > MAX_CONVERSATION_ID_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "conversationId 不合法");
        }
        return repository.find(conversationId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "没有该会话的用量记录"));
    }
}

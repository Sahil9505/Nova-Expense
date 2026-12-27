package com.nova.ai.port;

import com.nova.ai.AiCopilotException;
import com.nova.ai.config.AiProperties;
import com.nova.common.exception.ErrorCode;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class OpenRouterChatGatewayTest {

    private AiProperties configuredProps() {
        AiProperties props = new AiProperties();
        props.setApiKey("sk-or-test-key");
        props.setModel("openrouter/free");
        props.setBaseUrl("https://openrouter.ai/api");
        props.setTemperature(0.2);
        props.setMaxTokens(1024);
        props.setFallbackMessage("The AI assistant is temporarily unavailable.");
        return props;
    }

    @Test
    void noKeyThrowsUnavailable() {
        OpenRouterChatGateway gateway = new OpenRouterChatGateway(null, configuredProps());
        assertThatThrownBy(() -> gateway.generate("sys", List.of("hi")))
                .isInstanceOf(AiCopilotException.class)
                .extracting(e -> ((AiCopilotException) e).getErrorCode())
                .isEqualTo(ErrorCode.AI_UNAVAILABLE);
    }

    @Test
    void badKey401TranslatesToUnavailable() {
        ChatClient client = mockClientThrowing(new RuntimeException("401 Unauthorized: Invalid API key"));
        OpenRouterChatGateway gateway = new OpenRouterChatGateway(client, configuredProps());
        assertThatThrownBy(() -> gateway.generate("sys", List.of("hi")))
                .isInstanceOf(AiCopilotException.class)
                .extracting(e -> ((AiCopilotException) e).getErrorCode())
                .isEqualTo(ErrorCode.AI_UNAVAILABLE);
    }

    @Test
    void timeoutTranslatesToAiTimeout() {
        ChatClient client = mockClientThrowing(new RuntimeException("Read timed out"));
        OpenRouterChatGateway gateway = new OpenRouterChatGateway(client, configuredProps());
        assertThatThrownBy(() -> gateway.generate("sys", List.of("hi")))
                .isInstanceOf(AiCopilotException.class)
                .extracting(e -> ((AiCopilotException) e).getErrorCode())
                .isEqualTo(ErrorCode.AI_TIMEOUT);
    }

    @Test
    void rateLimit429TranslatesToAiRateLimited() {
        ChatClient client = mockClientThrowing(new RuntimeException("429 Too Many Requests: rate limit exceeded"));
        OpenRouterChatGateway gateway = new OpenRouterChatGateway(client, configuredProps());
        assertThatThrownBy(() -> gateway.generate("sys", List.of("hi")))
                .isInstanceOf(AiCopilotException.class)
                .extracting(e -> ((AiCopilotException) e).getErrorCode())
                .isEqualTo(ErrorCode.AI_RATE_LIMITED);
    }

    private ChatClient mockClientThrowing(RuntimeException ex) {
        ChatClient client = mock(ChatClient.class);
        ChatClient.ChatClientRequestSpec spec = mock(ChatClient.ChatClientRequestSpec.class);
        when(client.prompt()).thenReturn(spec);
        when(spec.system(anyString())).thenReturn(spec);
        when(spec.user(anyString())).thenReturn(spec);
        when(spec.call()).thenThrow(ex);
        return client;
    }
}

package dev.gdinizds.discordaibot.adapter.out.openrouter;

import dev.langchain4j.data.message.ChatMessage;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.model.chat.Capability;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.model.chat.request.ChatRequest;
import dev.langchain4j.model.chat.request.ChatRequestParameters;
import dev.langchain4j.model.chat.request.ToolChoice;
import dev.langchain4j.model.chat.response.ChatResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Once the tool rounds are used up, asks for an answer with tools disabled, so the user gets what was already
 * found instead of the fallback message. Counts calls: use one instance per conversation turn.
 */
class FinalAnswerChatModel implements ChatModel {

    static final String INSTRUCTION = """
            [Aviso do sistema: o limite de ferramentas desta resposta acabou. Responda agora à solicitação atual \
            com o que você já obteve. Se algo ficou sem confirmação, diga isso em uma frase; não invente dados.]""";

    private static final Logger log = LoggerFactory.getLogger(FinalAnswerChatModel.class);

    private final ChatModel delegate;
    private final int maxToolRounds;
    private final AtomicInteger calls = new AtomicInteger();

    FinalAnswerChatModel(ChatModel delegate, int maxToolRounds) {
        this.delegate = delegate;
        this.maxToolRounds = maxToolRounds;
    }

    @Override
    public ChatResponse doChat(ChatRequest request) {
        if (calls.incrementAndGet() <= maxToolRounds) return delegate.chat(request);

        log.warn("Tool limit of {} rounds reached, asking for a final answer without tools", maxToolRounds);
        List<ChatMessage> messages = new ArrayList<>(request.messages());
        messages.add(UserMessage.from(INSTRUCTION));
        return delegate.chat(ChatRequest.builder()
                .messages(messages)
                .parameters(request.parameters().overrideWith(
                        ChatRequestParameters.builder().toolChoice(ToolChoice.NONE).build()))
                .build());
    }

    @Override
    public ChatRequestParameters defaultRequestParameters() {
        return delegate.defaultRequestParameters();
    }

    @Override
    public Set<Capability> supportedCapabilities() {
        return delegate.supportedCapabilities();
    }
}

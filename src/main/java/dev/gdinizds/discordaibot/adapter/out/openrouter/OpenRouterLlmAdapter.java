package dev.gdinizds.discordaibot.adapter.out.openrouter;

import dev.gdinizds.discordaibot.application.port.out.LlmPort;
import dev.gdinizds.discordaibot.domain.model.AiAnswer;
import dev.gdinizds.discordaibot.domain.model.BinaryPart;
import dev.gdinizds.discordaibot.domain.model.ChatTurn;
import dev.gdinizds.discordaibot.domain.model.LlmPrompt;
import dev.gdinizds.discordaibot.domain.model.OutboundImage;
import dev.gdinizds.discordaibot.domain.model.TokenUsage;
import dev.langchain4j.data.message.AiMessage;
import dev.langchain4j.data.message.Content;
import dev.langchain4j.data.message.ImageContent;
import dev.langchain4j.data.message.PdfFileContent;
import dev.langchain4j.data.message.SystemMessage;
import dev.langchain4j.data.message.TextContent;
import dev.langchain4j.data.message.UserMessage;
import dev.langchain4j.memory.chat.MessageWindowChatMemory;
import dev.langchain4j.service.Result;

import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Objects;

public class OpenRouterLlmAdapter implements LlmPort {

    /** Room for the current turn, so many tool rounds do not push the question out of the window. */
    private static final int TURN_MESSAGES = 200;

    private final AssistantFactory assistants;
    private final String model;

    public OpenRouterLlmAdapter(AssistantFactory assistants) {
        this(assistants, null);
    }

    public OpenRouterLlmAdapter(AssistantFactory assistants, String model) {
        this.assistants = assistants;
        this.model = model;
    }

    @Override
    public AiAnswer answer(LlmPrompt prompt) {
        var memory = MessageWindowChatMemory.withMaxMessages(prompt.history().size() + TURN_MESSAGES);
        memory.add(SystemMessage.from(prompt.systemPrompt()));
        for (ChatTurn turn : prompt.history()) {
            memory.add(switch (turn.role()) {
                case USER -> UserMessage.from(turn.content());
                case ASSISTANT -> AiMessage.from(turn.content());
            });
        }

        AssistantFactory.Session session = assistants.create(prompt.key(), prompt.correlationId(), memory);
        Result<String> result = session.assistant().chat(currentContents(prompt));

        String content = result.content();
        List<OutboundImage> images = session.images().get();
        if ((content == null || content.isBlank()) && images.isEmpty()) {
            throw new EmptyResponseException("LLM returned empty or blank content (model=" + model + ")");
        }

        List<String> toolsUsed = result.toolExecutions() == null ? List.of() : result.toolExecutions().stream()
                .map(execution -> execution.request().name())
                .distinct()
                .toList();
        return new AiAnswer(content == null ? "" : content, toolsUsed, usage(result), false,
                images, model);
    }

    private static List<Content> currentContents(LlmPrompt prompt) {
        List<Content> contents = new ArrayList<>();
        contents.add(TextContent.from(prompt.userText()));
        for (BinaryPart part : prompt.binaries()) {
            String base64 = Base64.getEncoder().encodeToString(part.data());
            contents.add(switch (part.kind()) {
                case PDF -> PdfFileContent.from(base64, part.mimeType());
                default -> ImageContent.from(base64, part.mimeType());
            });
        }
        return contents;
    }

    private static TokenUsage usage(Result<String> result) {
        var usage = result.tokenUsage();
        if (usage == null) return TokenUsage.NONE;
        int input = Objects.requireNonNullElse(usage.inputTokenCount(), 0);
        int output = Objects.requireNonNullElse(usage.outputTokenCount(), 0);
        Integer total = usage.totalTokenCount();
        if (total != null && total - input > output) output = total - input;
        return new TokenUsage(input, output);
    }
}


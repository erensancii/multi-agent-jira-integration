package com.agentcontrol.app;

import com.agentcontrol.app.jira.application.JiraIntake;

import com.agentcontrol.core.JiraSignature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@ConditionalOnProperty(name = "agentcontrol.jira.enabled", havingValue = "true")
class JiraWebhookApi {
    private static final int MAX_BODY_BYTES = 256 * 1024;
    private static final int MAX_DESCRIPTION_LENGTH = 8000;

    private final JiraIntake intake;
    private final ObjectMapper json;
    private final UUID organizationId;
    private final String secret;
    private final UUID sourceCloudId;

    JiraWebhookApi(JiraIntake intake, ObjectMapper json,
                   @Value("${agentcontrol.jira.organization-id}") UUID organizationId,
                   @Value("${agentcontrol.jira.secret}") String secret,
                   @Value("${agentcontrol.jira.cloud-id}") String cloudId) {
        if (secret.isBlank() || secret.getBytes(StandardCharsets.UTF_8).length < 32) {
            throw new IllegalArgumentException("Set a Jira webhook secret with at least 32 UTF-8 bytes");
        }
        this.intake = intake;
        this.json = json;
        this.organizationId = organizationId;
        this.secret = secret;
        this.sourceCloudId = cloudId.isBlank() ? null : UUID.fromString(cloudId);
    }

    @PostMapping(value = "/api/webhooks/jira", consumes = MediaType.APPLICATION_JSON_VALUE)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void receive(HttpServletRequest request,
                 @RequestHeader(value = "X-Hub-Signature", required = false) String signature) throws IOException {
        byte[] body = request.getInputStream().readNBytes(MAX_BODY_BYTES + 1);
        if (body.length > MAX_BODY_BYTES) {
            throw new ResponseStatusException(HttpStatus.PAYLOAD_TOO_LARGE);
        }
        if (!JiraSignature.matches(secret, body, signature)) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Invalid Jira webhook signature");
        }

        JsonNode delivery;
        try {
            delivery = json.readTree(body);
        } catch (IOException malformedJson) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Malformed Jira webhook JSON");
        }
        if (delivery == null || !delivery.isObject()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expected a Jira webhook object");
        }

        String event = delivery.path("webhookEvent").asText();
        if (!event.equals("jira:issue_created") && !event.equals("jira:issue_updated")) {
            return;
        }
        JsonNode issue = delivery.path("issue");
        JsonNode fields = issue.path("fields");
        if (!hasReadyLabel(fields.path("labels"))) {
            return;
        }

        String issueId = requiredText(issue.path("id"), 64);
        String issueKey = requiredText(issue.path("key"), 120);
        String projectKey = requiredText(fields.path("project").path("key"), 64);
        intake.receive(organizationId, issueId, issueKey, projectKey, event, sourceCloudId,
                priorityRank(fields.path("priority").path("name").asText("")),
                issueSummary(fields.path("summary").textValue()), issueDescription(fields.path("description")));
    }

    private static String issueDescription(JsonNode field) {
        var text = new StringBuilder();
        if (field.isTextual()) {
            appendDescriptionText(text, field.textValue());
        } else if ("doc".equals(field.path("type").textValue())) {
            appendDescriptionNode(text, field, 0);
        }
        String description = text.toString().strip();
        return description.isEmpty() ? null : description;
    }

    private static void appendDescriptionNode(StringBuilder text, JsonNode node, int depth) {
        if (depth > 32 || text.length() >= MAX_DESCRIPTION_LENGTH) return;
        String type = node.path("type").asText("");
        if ("text".equals(type) && node.path("text").isTextual()) {
            appendDescriptionText(text, node.path("text").textValue());
        }
        JsonNode content = node.path("content");
        if (content.isArray()) {
            for (JsonNode child : content) {
                if (text.length() >= MAX_DESCRIPTION_LENGTH) break;
                appendDescriptionNode(text, child, depth + 1);
            }
        }
        switch (type) {
            case "paragraph", "heading", "codeBlock", "hardBreak", "tableCell", "tableHeader" ->
                    appendDescriptionText(text, "\n");
            default -> { }
        }
    }

    private static void appendDescriptionText(StringBuilder target, String value) {
        for (int offset = 0; offset < value.length() && target.length() < MAX_DESCRIPTION_LENGTH;) {
            int codePoint = value.codePointAt(offset);
            offset += Character.charCount(codePoint);
            if (codePoint != '\n' && codePoint != '\t' &&
                    (Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT
                            || Character.getType(codePoint) == Character.SURROGATE)) {
                codePoint = ' ';
            }
            if (target.length() + Character.charCount(codePoint) > MAX_DESCRIPTION_LENGTH) break;
            target.appendCodePoint(codePoint);
        }
    }

    static String issueSummary(String value) {
        if (value == null) return null;

        StringBuilder plainText = new StringBuilder();
        value.codePoints().limit(255).forEach(codePoint -> plainText.appendCodePoint(
                Character.isISOControl(codePoint) || Character.getType(codePoint) == Character.FORMAT
                        || (codePoint >= Character.MIN_SURROGATE && codePoint <= Character.MAX_SURROGATE)
                        ? ' ' : codePoint));
        String summary = plainText.toString().strip();
        return summary.isEmpty() ? null : summary;
    }


    static int priorityRank(String name) {
        return switch (name.strip().toLowerCase(Locale.ROOT)) {
            case "highest" -> 0;
            case "high" -> 1;
            case "low" -> 3;
            case "lowest" -> 4;
            default -> 2;
        };
    }

    private static boolean hasReadyLabel(JsonNode labels) {
        if (!labels.isArray()) return false;
        for (JsonNode label : labels) {
            if ("ai-ready".equals(label.textValue())) return true;
        }
        return false;
    }

    private static String requiredText(JsonNode field, int maxLength) {
        String value = field.textValue();
        if (value == null || value.isBlank() || value.length() > maxLength || value.indexOf(0) >= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Missing or invalid Jira issue metadata");
        }
        return value;
    }
}

package com.cacch.integration.common.dto.wecom;

import com.cacch.integration.common.enums.wecom.WebhookAlertEnum;
import lombok.Getter;
import org.springframework.util.StringUtils;

import java.util.Objects;

/**
 * 平台级企微 Webhook 告警指令 — 业务信息由 {@link WebhookAlertEnum} 承载
 *
 * <p>调用方只需声明告警类型并传入动态提示信息（对象、上下文、错误等），
 * 业务域、标题、默认对象、去重类型与 @ 策略均由枚举决定。</p>
 *
 * @author hongfu_zhou@cacch.com
 */
@Getter
public class WebhookAlertCommand {

    /**
     * 告警类型（业务域、标题、去重类型等静态信息）
     */
    private final WebhookAlertEnum type;

    /**
     * 告警对象（任务名、对象名等），为空时使用类型默认对象
     */
    private final String subject;

    /**
     * 附加上下文（可选）
     */
    private final String context;

    /**
     * 补充说明（可选）
     */
    private final String detail;

    /**
     * 错误信息文本（与 error 二选一）
     */
    private final String errorMessage;

    /**
     * 异常对象（与 errorMessage 二选一）
     */
    private final Throwable error;

    /**
     * 去重 ID，为空时使用告警对象
     */
    private final String dedupId;

    /**
     * 是否跳过去重
     */
    private final boolean skipDedup;

    /**
     * 是否 @ 配置中的手机号；null 表示使用类型默认策略
     */
    private final Boolean mention;

    private WebhookAlertCommand(Builder builder) {
        this.type = builder.type;
        this.subject = builder.subject;
        this.context = builder.context;
        this.detail = builder.detail;
        this.errorMessage = builder.errorMessage;
        this.error = builder.error;
        this.dedupId = builder.dedupId;
        this.skipDedup = builder.skipDedup;
        this.mention = builder.mention;
    }

    /**
     * 基于告警类型创建构建器
     *
     * @param type 告警类型
     * @return 告警命令构建器
     */
    public static Builder builder(WebhookAlertEnum type) {
        return new Builder(type);
    }

    public String getBiz() {
        return type.getBiz();
    }

    public String getTitle() {
        return type.getTitle();
    }

    public String getDedupType() {
        return type.getDedupType();
    }

    /**
     * 解析告警对象：优先使用调用方传入值，为空时回退枚举默认对象
     *
     * @return 告警对象
     */
    public String resolveSubject() {
        return StringUtils.hasText(subject) ? subject : type.getDefaultSubject();
    }

    /**
     * 解析 @ 策略：调用方显式指定时优先，否则使用枚举默认值
     *
     * @return 是否需要 @ 配置中的手机号
     */
    public boolean resolveMention() {
        return mention != null ? mention : type.isMention();
    }

    /**
     * 告警命令构建器
     */
    public static final class Builder {

        private final WebhookAlertEnum type;
        private String subject;
        private String context;
        private String detail;
        private String errorMessage;
        private Throwable error;
        private String dedupId;
        private boolean skipDedup;
        private Boolean mention;

        private Builder(WebhookAlertEnum type) {
            this.type = Objects.requireNonNull(type, "告警类型不能为空");
        }

        public Builder subject(String subject) {
            this.subject = subject;
            return this;
        }

        public Builder context(String context) {
            this.context = context;
            return this;
        }

        public Builder detail(String detail) {
            this.detail = detail;
            return this;
        }

        public Builder errorMessage(String errorMessage) {
            this.errorMessage = errorMessage;
            return this;
        }

        public Builder error(Throwable error) {
            this.error = error;
            return this;
        }

        public Builder dedupId(String dedupId) {
            this.dedupId = dedupId;
            return this;
        }

        public Builder skipDedup(boolean skipDedup) {
            this.skipDedup = skipDedup;
            return this;
        }

        public Builder mention(Boolean mention) {
            this.mention = mention;
            return this;
        }

        public WebhookAlertCommand build() {
            return new WebhookAlertCommand(this);
        }
    }
}

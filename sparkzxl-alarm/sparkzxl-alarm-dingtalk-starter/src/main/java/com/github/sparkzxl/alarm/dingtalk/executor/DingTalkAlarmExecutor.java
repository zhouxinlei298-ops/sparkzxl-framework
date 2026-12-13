package com.github.sparkzxl.alarm.dingtalk.executor;

import cn.hutool.http.ContentType;
import cn.hutool.http.HttpRequest;
import com.github.sparkzxl.alarm.dingtalk.sign.DingTalkAlarmSignAlgorithm;
import com.github.sparkzxl.alarm.entity.AlarmResponse;
import com.github.sparkzxl.alarm.entity.MsgType;
import com.github.sparkzxl.alarm.enums.AlarmChannel;
import com.github.sparkzxl.alarm.enums.AlarmErrorEnum;
import com.github.sparkzxl.alarm.exception.AlarmException;
import com.github.sparkzxl.alarm.exception.AsyncCallException;
import com.github.sparkzxl.alarm.executor.AbstractAlarmExecutor;
import com.github.sparkzxl.alarm.properties.AlarmProperties;
import com.github.sparkzxl.alarm.sign.BaseSign;
import com.github.sparkzxl.alarm.util.AlarmUtils;
import com.github.sparkzxl.core.json.JsonUtils;
import java.util.concurrent.CompletableFuture;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

/**
 * description: 钉钉告警执行器
 *
 * @author zhouxinlei
 * @since 2022-05-24 09:03:17
 */
@Slf4j
public class DingTalkAlarmExecutor extends AbstractAlarmExecutor {

    private final DingTalkAlarmSignAlgorithm alarmSignAlgorithm;

    public DingTalkAlarmExecutor(DingTalkAlarmSignAlgorithm alarmSignAlgorithm) {
        this.alarmSignAlgorithm = alarmSignAlgorithm;
        log.debug("DingTalk Alarm Executor has been loaded, className:{}", this.getClass().getName());
    }

    @Override
    protected <T extends MsgType> AlarmResponse sendAlarm(String alarmId, AlarmProperties.AlarmConfig alarmConfig, T message) {
        try {
            StringBuilder url = new StringBuilder(alarmConfig.getRobotUrl()).append(alarmConfig.getTokenId());
            // 处理签名问题
            if (StringUtils.isNotEmpty((alarmConfig.getSecret()))) {
                BaseSign sign = alarmSignAlgorithm.sign(alarmConfig.getSecret().trim());
                url.append(sign.transfer());
            }
            String webhook = url.toString();
            String json = JsonUtils.getJson().toJson(message);
            if (log.isDebugEnabled()) {
                log.debug("dingtalk webhook=***/{}, length={}", AlarmUtils.maskTokenId(alarmConfig.getTokenId()), json.length());
            }
            if (alarmConfig.isAsync()) {
                CompletableFuture.runAsync(() -> doSend(webhook, json, alarmId, message), alarmThreadPoolExecutor);
                return AlarmResponse.success(alarmId, alarmId);
            }
            return AlarmResponse.success(alarmId, post(webhook, json));
        } catch (Exception e) {
            exceptionCallback(alarmId, message, new AlarmException(e));
            return AlarmResponse.failed(alarmId, AlarmErrorEnum.SEND_MESSAGE_FAILED);
        }
    }

    private <T extends MsgType> void doSend(String webhook, String json, String alarmId, T message) {
        String body;
        try {
            body = post(webhook, json);
        } catch (Exception e) {
            exceptionCallback(alarmId, message, new AsyncCallException(e));
            return;
        }
        try {
            alarmAsyncCallback.execute(alarmId, body);
        } catch (Exception e) {
            log.warn("alarm async callback failed, alarmId={}", alarmId, e);
        }
    }

    private String post(String webhook, String json) {
        return HttpRequest.post(webhook)
                .setConnectionTimeout(alarmProperties.getHttpConnectTimeoutMs())
                .setReadTimeout(alarmProperties.getHttpReadTimeoutMs())
                .contentType(ContentType.JSON.getValue())
                .body(json)
                .execute()
                .body();
    }

    @Override
    public String named() {
        return AlarmChannel.DINGTALK.getType();
    }
}

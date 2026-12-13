package com.github.sparkzxl.alarm.feishutalk.executor;

import cn.hutool.http.ContentType;
import cn.hutool.http.HttpRequest;
import com.github.sparkzxl.alarm.entity.AlarmResponse;
import com.github.sparkzxl.alarm.entity.MsgType;
import com.github.sparkzxl.alarm.enums.AlarmChannel;
import com.github.sparkzxl.alarm.exception.AlarmException;
import com.github.sparkzxl.alarm.exception.AsyncCallException;
import com.github.sparkzxl.alarm.executor.AbstractAlarmExecutor;
import com.github.sparkzxl.alarm.feishutalk.sign.FeiShuTalkAlarmSignAlgorithm;
import com.github.sparkzxl.alarm.properties.AlarmProperties;
import com.github.sparkzxl.alarm.sign.SignResult;
import com.github.sparkzxl.alarm.util.AlarmUtils;
import java.util.concurrent.CompletableFuture;
import lombok.extern.slf4j.Slf4j;
import org.apache.commons.lang3.StringUtils;

/**
 * description: 飞书告警执行器
 *
 * @author zhouxinlei
 * @since 2022-05-24 09:19:34
 */
@Slf4j
public class FeiShuTalkAlarmExecutor extends AbstractAlarmExecutor {

    private final FeiShuTalkAlarmSignAlgorithm alarmSignAlgorithm;

    public FeiShuTalkAlarmExecutor(FeiShuTalkAlarmSignAlgorithm alarmSignAlgorithm) {
        this.alarmSignAlgorithm = alarmSignAlgorithm;
        log.debug("FeiShuTalk Alarm Executor has been loaded, className:{}", this.getClass().getName());
    }

    @Override
    protected <T extends MsgType> AlarmResponse sendAlarm(String alarmId, AlarmProperties.AlarmConfig alarmConfig, T message) {
        try {
            String webhook = alarmConfig.getRobotUrl() + alarmConfig.getTokenId();
            // 处理签名问题
            if (StringUtils.isNotEmpty((alarmConfig.getSecret()))) {
                SignResult signResult = alarmSignAlgorithm.sign(alarmConfig.getSecret().trim());
                message.signAttributes(signResult);
            }
            String json = message.toJson();
            if (log.isDebugEnabled()) {
                log.debug("feishutalk webhook=***/{}, length={}", AlarmUtils.maskTokenId(alarmConfig.getTokenId()), json.length());
            }
            if (alarmConfig.isAsync()) {
                CompletableFuture.runAsync(() -> doSend(webhook, json, alarmId, message), alarmThreadPoolExecutor);
                return AlarmResponse.success(alarmId, alarmId);
            }
            return AlarmResponse.success(alarmId, post(webhook, json));
        } catch (Exception e) {
            exceptionCallback(alarmId, message, new AlarmException(e));
            return AlarmResponse.failed(alarmId, e.getMessage());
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
        return AlarmChannel.FEISHU.getType();
    }
}

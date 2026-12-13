package com.github.sparkzxl.alarm.dingtalk.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.sparkzxl.core.json.JsonUtils;
import org.junit.jupiter.api.Test;

class DingTalkTextTest {

    @Test
    void keepsIsAtAllAndOmitsInternalChannel() throws Exception {
        DingTalkText message = new DingTalkText(new DingTalkText.Text("test"));
        message.setAt(new Message.At(true));
        JsonNode body = new ObjectMapper().readTree(JsonUtils.getJson().toJson(message));
        assertFalse(body.has("alarmChannel"));
        assertEquals(true, body.path("at").path("isAtAll").booleanValue());
    }
}

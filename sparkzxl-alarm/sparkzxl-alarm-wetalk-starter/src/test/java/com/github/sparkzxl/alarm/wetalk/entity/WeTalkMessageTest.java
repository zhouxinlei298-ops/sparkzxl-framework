package com.github.sparkzxl.alarm.wetalk.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.github.sparkzxl.alarm.entity.BaseImageText;
import com.github.sparkzxl.core.json.JsonUtils;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import org.junit.jupiter.api.Test;

class WeTalkMessageTest {

    @Test
    void skipsNonListVariablesBeforeArticles() {
        WeNews news = new WeNews(new ArrayList<>());
        Map<String, Object> variables = new LinkedHashMap<>();
        variables.put("state", "ok");
        variables.put("articles", Collections.singletonList(BaseImageText.instance("title", "description", "url", "pic")));
        news.transfer(variables);
        assertEquals(1, news.getNews().getArticles().size());
        WeNews.News.Article article = news.getNews().getArticles().get(0);
        assertEquals("title", article.getTitle());
        assertEquals("description", article.getDescription());
        assertEquals("url", article.getUrl());
        assertEquals("pic", article.getPicurl());
    }

    @Test
    void keepsMentionFieldNamesAndOmitsInternalChannel() throws Exception {
        WeText.Text text = new WeText.Text("test");
        text.setMentioned_list(Collections.singletonList("user"));
        text.setMentioned_mobile_list(Collections.singleton("mobile"));
        JsonNode body = new ObjectMapper().readTree(JsonUtils.getJson().toJson(new WeText(text)));
        assertFalse(body.has("alarmChannel"));
        assertEquals("user", body.path("text").path("mentioned_list").path(0).asText());
        assertEquals("mobile", body.path("text").path("mentioned_mobile_list").path(0).asText());
    }
}

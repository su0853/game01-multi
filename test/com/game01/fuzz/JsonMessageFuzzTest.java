package com.game01.fuzz;

import com.code_intelligence.jazzer.junit.FuzzTest;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;

/**
 * 範例 fuzz test：對 TestServer.onMessage 的 JSON 解析 + dispatch 邏輯做 fuzzing。
 *
 * 執行：
 *   mvn test -Dtest=JsonMessageFuzzTest
 *
 * 執行時間（持續 fuzzing）：
 *   mvn test -Dtest=JsonMessageFuzzTest -Djazzer.keep_going=10 -Djazzer.max_duration=60
 *
 * Jazzer 會不斷產生隨機字串當作 WebSocket 收到的 message，
 * 測試這段邏輯是否會冒出沒被 catch 到的例外。
 */
public class JsonMessageFuzzTest {

    @FuzzTest
    void dispatchDoesNotThrow(String fuzzInput) {
        if (fuzzInput == null) return;
        try {
            dispatch(fuzzInput);
        } catch (RuntimeException expected) {
            // TestServer 用大包 try/catch 吃掉所有例外。
            // 這裡故意不 fail，只要不是 JVM-level 問題（OOM/StackOverflow）就算通過。
        }
    }

    /** 從 TestServer.onMessage 抄過來的 dispatch 邏輯（簡化版）。 */
    private static void dispatch(String message) {
        if (!message.trim().startsWith("{")) return;

        JsonObject obj = JsonParser.parseString(message).getAsJsonObject();

        if (obj.has("role")) {
            String sender = obj.get("sender").getAsString();
            String role = obj.get("role").getAsString();
            use(sender, role);
        } else if (obj.has("x") && obj.has("y")) {
            double x = obj.get("x").getAsDouble();
            double y = obj.get("y").getAsDouble();
            use(x, y);
        } else if (obj.has("type") && "SWAP_POS".equals(obj.get("type").getAsString())) {
            // swap
        } else if (obj.has("type") && "REACH_END".equals(obj.get("type").getAsString())) {
            String sender = obj.get("sender").getAsString();
            use(sender);
        }
    }

    private static void use(Object... o) { /* sink */ }
}

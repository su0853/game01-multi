package com.game01.fuzz;

import com.code_intelligence.jazzer.junit.FuzzTest;
import com.game01.network.TestServer;

import java.io.OutputStream;
import java.io.PrintStream;
import java.lang.reflect.Field;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;

/**
 * Server 端 harness：對真的 TestServer.onMessage 做 fuzz（規劃見 FUZZ_PLAN.md）。
 *
 * 兩個起始狀態，每次執行都重建 server：
 *   fullSessionMessages：選角前（主要）。前綴為空，種子是完整一局的訊息。
 *   gameStartedMessages：雙方完成選角（輔助）。先送兩則選角訊息當前綴。
 * 輸入：每一行是一則 WebSocket 訊息。
 * Oracle：O1（例外逃出 / hang，由 Jazzer 偵測）、O3（狀態集合大小上限）、R1（START 至多一次）。
 *
 * Regression 模式：mvn test "-Dtest=ServerMessageFuzzTest"
 * Fuzzing 模式（PowerShell）：$env:JAZZER_FUZZ = "1"; mvn test "-Dtest=ServerMessageFuzzTest#fullSessionMessages"
 */
class ServerMessageFuzzTest {

    private static final int MAX_PLAYERS = 2;
    private static final int MAX_MESSAGES = 64;
    private static final String[] ROLE_PREFIX = {
        "{\"sender\":\"11111111-1111-1111-1111-111111111111\",\"role\":\"FAST\"}",
        "{\"sender\":\"22222222-2222-2222-2222-222222222222\",\"role\":\"HIGH_JUMP\"}",
    };

    private static final PrintStream SILENT = new PrintStream(OutputStream.nullOutputStream());

    @FuzzTest
    void fullSessionMessages(byte[] input) throws Exception {
        run(new String[0], input);
    }

    @FuzzTest
    void gameStartedMessages(byte[] input) throws Exception {
        run(ROLE_PREFIX, input);
    }

    private static void run(String[] prefix, byte[] input) throws Exception {
        String[] messages = new String(input, StandardCharsets.UTF_8).split("\n", MAX_MESSAGES + 1);

        CapturingServer server = new CapturingServer();
        PrintStream out = System.out;
        PrintStream err = System.err;
        // TestServer 對每則壞訊息都會印 log / stack trace，不關掉會嚴重拖慢執行速度
        System.setOut(SILENT);
        System.setErr(SILENT);
        try {
            for (String m : prefix) server.onMessage(null, m);
            if (prefix.length > 0 && server.startCount() != 1) {
                throw new IllegalStateException("前綴沒有讓 server 進入遊戲階段，harness 設定有誤");
            }

            for (int i = 0; i < Math.min(messages.length, MAX_MESSAGES); i++) {
                server.onMessage(null, messages[i]);
                checkStateBounds(server, messages, i);
                checkSingleStart(server, messages, i);
            }
        } finally {
            System.setOut(out);
            System.setErr(err);
        }
    }

    private static void checkStateBounds(TestServer server, String[] messages, int index) throws Exception {
        int choices = ((Map<?, ?>) readField(server, "choices")).size();
        int arrived = ((Collection<?>) readField(server, "arrivedClients")).size();
        if (choices > MAX_PLAYERS || arrived > MAX_PLAYERS) {
            throw new AssertionError(String.format(
                "O3 違反：choices=%d, arrivedClients=%d（上限 %d），第 %d 則訊息：%s",
                choices, arrived, MAX_PLAYERS, index, messages[index]));
        }
    }

    private static void checkSingleStart(CapturingServer server, String[] messages, int index) {
        int starts = server.startCount();
        if (starts > 1) {
            throw new AssertionError(String.format(
                "R1 違反：START 已送出 %d 次，第 %d 則訊息：%s", starts, index, messages[index]));
        }
    }

    private static Object readField(Object target, String name) throws Exception {
        Field f = TestServer.class.getDeclaredField(name);
        f.setAccessible(true);
        return f.get(target);
    }

    /** 不呼叫 start()，所以不會綁定 port；broadcast 改為收集輸出。 */
    private static final class CapturingServer extends TestServer {
        final List<String> broadcasts = new ArrayList<>();

        CapturingServer() {
            super(0);
        }

        @Override
        public void broadcast(String text) {
            broadcasts.add(text);
        }

        int startCount() {
            int n = 0;
            for (String b : broadcasts) if ("START".equals(b)) n++;
            return n;
        }
    }
}

# Fuzz Testing 規劃

這份文件記錄本專案對 WebSocket 訊息處理做 fuzz testing 的規劃、目的、使用工具,以及結果分析的方式。

## 1. 目標

對 `TestServer.onMessage(String)` 的 JSON 訊息 dispatch 邏輯做模糊測試,找出:

- 未被 `catch` 攔截的例外(JVM 層級錯誤,例如 OOM、StackOverflow)
- 型別混淆造成的錯誤(欄位是陣列卻當字串讀)
- 必要欄位缺失造成的 NullPointerException(現有 code 大多沒做 `has()` 檢查就 `get().getAsString()`)
- 遊戲邏輯漏洞(攻擊者能讓 `arrivedClients` 無限成長、冒充他人觸發 `ALL_REACHED` 等)

## 2. 為什麼 fuzz WebSocket 而不是 UI 輸入

Fuzz 的目標是「程式會解析的不受信任資料」,不是「使用者能接觸的介面」。

| 來源 | 受信任程度 | 適合 fuzz |
|---|---|---|
| IP / 房間名輸入 | 使用者自己打的 | 否(JDK parser 已被測爛) |
| FXML / 設定檔 | 開發者放的 | 否 |
| **WebSocket 收到的 JSON** | **完全不受信任** | **是** |
| 鍵盤操作 | 使用者自己打的 | 否 |

Server 的 `onMessage(String)` 是**信任邊界**:字串進來那一刻,不能假設它合法、欄位齊全、數字在範圍內。對手 client 不一定跑本專案的 `TestClient`,可能用 `wscat`、python、瀏覽器 devtools 自己手打任意 JSON。

## 3. 使用工具

| 工具 | 用途 |
|---|---|
| **Jazzer** (`com.code-intelligence:jazzer-junit:0.22.1`) | Coverage-guided fuzzer,觀察每次輸入觸發的分支,自動演化出能走到新路徑的 input |
| **JUnit 5** (`jupiter-api:5.10.2`) | `@FuzzTest` 註解掛在 JUnit 上,用 `mvn test` 就能跑 |
| **Gson** (`2.10.1`) | 跟 production code 一樣的 JSON parser,保證 fuzz 行為跟真實情況一致 |
| **Maven Surefire** (`3.2.5`) | 執行 `@FuzzTest` 方法 |

Coverage-guided 是重點:不是純隨機 bytes,Jazzer 會記住「這段 input 多走了一條分支」就把它留下當種子,慢慢往沒走過的 code path 鑽。純隨機幾乎不可能產出合法 JSON 的開頭 `{"role":`,但 coverage guidance 幾分鐘內就會自己長出來。

## 4. 執行方式

### 單次跑(預設約 5 分鐘)
```
mvn test -Dtest=JsonMessageFuzzTest
```

### 長時間跑(找更深的 bug)
```
mvn test -Dtest=JsonMessageFuzzTest -Djazzer.keep_going=10 -Djazzer.max_duration=300
```
- `keep_going=10`:發現 bug 不停,最多記錄 10 個再結束
- `max_duration=300`:跑 300 秒

### 回歸測試(crash 修好後驗證不再出現)
Jazzer 把每個 crash 存成 `.jazzer-fuzz/` 下的 corpus 檔案;之後 `mvn test` 會把這些檔案當單元測試再跑一次,確保 bug 不會回來。

## 5. 規劃分層

### Layer 1:Raw string fuzz(現狀)

**檔案**:`JsonMessageFuzzTest.java`
**輸入**:純隨機字串
**目標**:catch-all 範圍外的 crash(OOM、StackOverflow、Jazzer bug detector 警報)

**預期**:
- Gson parser 本身應該很硬,不太會 crash
- TestServer 的 `catch (Exception)` 包得很寬,絕大多數 NPE/型別錯誤會被吃掉
- 所以 Layer 1 多半只能驗證「沒有 JVM-level 問題」,拿不到遊戲邏輯層的洞

### Layer 2:結構化 fuzz(下一步)

**輸入**:Jazzer 的 `FuzzedDataProvider` 當 byte 水龍頭,生成「看起來像合法訊息」的 JSON
```
- 隨機選訊息類型 (role / xy / SWAP_POS / REACH_END)
- 每個欄位:
  - 80% 給合理值
  - 10% 給邊界值 (0, -1, Double.MAX_VALUE, NaN, "")
  - 10% 給錯型別 (數字欄位給陣列、字串欄位給物件)
```

**目標**:找 catch-all 吃不到的邏輯 bug,例如:
- `{"x":NaN,"y":NaN}` broadcast 出去 → client 端角色位置爆掉
- `{"type":"REACH_END","sender":"attacker1"}` 連送兩個不同 sender → 單人觸發 `ALL_REACHED`
- 超長 sender 字串造成 `arrivedClients` set 膨脹

### Layer 3:Stateful fuzz(更進階,目前不做)

把 fuzz input 切成多訊息序列,對同一個 server instance 連續丟,檢查不變量:
- `choices.size() <= maxPlayers`?
- `arrivedClients.size()` 有上限嗎?
- 同一個 sender 送兩次 role,會不會覆蓋?

這層需要先把 TestServer 可測性改好(見第 7 節),才划算做。

## 6. 結果分析

Jazzer 跑完會印類似:

```
INFO: Loaded 42 entries from corpus
#1234   REDUCE cov: 85 ft: 142 corp: 23/456b lim: 4096 exec/s: 1200 rss: 180Mb
...
== Java Exception: java.lang.NullPointerException
at com.game01.fuzz.JsonMessageFuzzTest.dispatch(...)
reproducer_path='.jazzer-fuzz/...'
```

讀的時候重點看三個數字:

| 指標 | 意義 | 期待值 |
|---|---|---|
| `cov` | 程式碼覆蓋率(走到的 edge 數) | 持續增長代表 fuzz 還在探索 |
| `corp` | 種子數量 / 總大小 | 越多代表 Jazzer 發現越多不同路徑 |
| `exec/s` | 每秒執行次數 | 越高越好,< 100 表示目標太慢需要簡化 |

**找到 crash 後**:
1. 打開 `reproducer_path` 看 Jazzer 給的最小復現輸入
2. 判斷是真 bug 還是測試程式本身的問題
3. 真 bug → 修 production code,把 reproducer 當 regression 保留
4. 假警報 → 在 fuzz test 把那種輸入排除

**Layer 1 → Layer 2 的轉換**:
當 Layer 1 跑 5 分鐘後:
- `cov` 停滯 + 沒有 crash → Layer 1 已達飽和,該升級 Layer 2
- 找到 crash → 先修完再升級
- `cov` 還在漲 → 再多跑一下

轉 Layer 2 後要重新記錄 `cov` 基準,因為輸入 grammar 改了,絕對值不能跨層比較。

## 7. 「把 TestServer 可測性改好」說明

現在的架構:
```
TestServer extends WebSocketServer
  - onMessage(WebSocket conn, String msg) {
      <dispatch 邏輯>
      broadcast(...)  // 直接呼叫 superclass
    }
```

問題:
- 要測 dispatch 必須 `new TestServer(port)` → 真的開 socket 佔用 port
- `broadcast()` 是 superclass method,測試中沒 client 連上,行為怪
- Fuzz test 現在只好把 dispatch 邏輯**複製**一份到 `JsonMessageFuzzTest.dispatch()`,production code 改了測試會漏改

重構方向(未來做):
```
class MessageHandler {
    State state = new State();
    List<Outbound> handle(String incoming) {  // 純 function
        // 原本 onMessage 內的 dispatch
        // broadcast 改成 return 一個 Outbound list
    }
}

class TestServer extends WebSocketServer {
    MessageHandler handler = new MessageHandler();
    public void onMessage(WebSocket conn, String msg) {
        for (Outbound o : handler.handle(msg)) broadcast(o.payload);
    }
}
```

好處:
- `MessageHandler` 是純 Java object,`new` 出來就能測,不開 socket
- Fuzz test 直接呼叫 `handler.handle(fuzzInput)`,不用再抄一份邏輯
- 可以斷言 return value(例如「這個輸入不該產生 broadcast」),Layer 3 stateful fuzz 才做得起來
- 單元測試也變簡單

成本:幾十行 refactor,風險低(行為不變,只是把 code 搬家)。

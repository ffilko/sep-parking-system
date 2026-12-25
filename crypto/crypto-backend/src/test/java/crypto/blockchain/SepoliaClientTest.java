package crypto.blockchain;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class SepoliaClientTest {
    @Test
    void readsReceiptCanonicalBlockAndDepth() throws Exception {
        var server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        var mapper = new ObjectMapper();
        var calls = new ArrayList<String>();
        String hash = "0x" + "a".repeat(64);
        String block = "0x" + "b".repeat(64);
        server.createContext("/", exchange -> {
            try (exchange) {
                var request = mapper.readTree(exchange.getRequestBody());
                String method = request.get("method").asString();
                calls.add(method);
                Object result = switch (method) {
                    case "eth_getTransactionByHash" -> Map.of("hash", hash, "blockHash", block,
                            "blockNumber", "0x10", "chainId", "0xaa36a7", "from", "0x" + "1".repeat(40),
                            "to", "0x" + "2".repeat(40), "value", "0xe8d4a51000", "input", "0xab");
                    case "eth_getTransactionReceipt" -> Map.of("transactionHash", hash, "blockHash", block,
                            "blockNumber", "0x10", "status", "0x1");
                    case "eth_getBlockByNumber" -> Map.of("hash", block, "number", "0x10", "timestamp", "0x100");
                    case "eth_blockNumber" -> "0x11";
                    default -> throw new IllegalArgumentException(method);
                };
                byte[] body = mapper.writeValueAsBytes(Map.of("jsonrpc", "2.0", "id", 1, "result", result));
                exchange.getResponseHeaders().set("Content-Type", "application/json");
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            }
        });
        server.start();
        try {
            var rpc = new SepoliaClient(URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
            var evidence = rpc.inspect(hash);
            assertEquals(11155111, evidence.chain());
            assertEquals(new BigInteger("1000000000000"), evidence.value());
            assertEquals(2, evidence.confirmations());
            assertTrue(evidence.success());
            assertEquals(List.of("eth_getTransactionByHash", "eth_getTransactionReceipt",
                    "eth_getBlockByNumber", "eth_blockNumber"), calls);
        } finally {
            server.stop(0);
        }
    }
}

package crypto.blockchain;

import crypto.config.CryptoProperties;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;

import java.math.BigInteger;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;

@Component
public class SepoliaClient {
    private final RestClient client;
    private final URI endpoint;

    @Autowired
    public SepoliaClient(CryptoProperties properties) {
        this(properties.ethereum().rpcUrl());
    }

    SepoliaClient(URI endpoint) {
        this.endpoint = endpoint;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3)).build());
        factory.setReadTimeout(Duration.ofSeconds(5));
        client = RestClient.builder().requestFactory(factory).build();
    }

    private JsonNode rpc(String method, Object... params) {
        var response = client.post().uri(endpoint)
                .body(Map.of("jsonrpc", "2.0", "id", 1, "method", method, "params", params))
                .retrieve().body(JsonNode.class);
        if (response == null || response.has("error") || !response.has("result")
                || response.path("id").asInt() != 1) {
            throw new IllegalStateException("Invalid Sepolia response");
        }
        return response.get("result");
    }

    private static BigInteger number(JsonNode node) {
        String value = node.asString();
        if (!value.matches("0x[0-9a-fA-F]{1,64}")) throw new IllegalStateException("Invalid quantity");
        return new BigInteger(value.substring(2), 16);
    }

    public record Evidence(long chain, String sender, String recipient, BigInteger value, String input,
                           long blockNumber, String blockHash, Instant timestamp, int confirmations, boolean success) {}

    public Evidence inspect(String hash) {
        JsonNode tx = rpc("eth_getTransactionByHash", hash);
        if (tx.isNull() || tx.path("blockNumber").isNull()) return null;
        JsonNode receipt = rpc("eth_getTransactionReceipt", hash);
        if (receipt.isNull()) return null;
        String height = tx.get("blockNumber").asString();
        String blockHash = tx.get("blockHash").asString();
        JsonNode block = rpc("eth_getBlockByNumber", height, false);
        if (block.isNull() || !blockHash.equals(block.get("hash").asString())
                || !height.equals(block.get("number").asString())
                || !hash.equalsIgnoreCase(tx.get("hash").asString())
                || !hash.equalsIgnoreCase(receipt.get("transactionHash").asString())
                || !blockHash.equals(receipt.get("blockHash").asString())
                || !height.equals(receipt.get("blockNumber").asString())) {
            throw new IllegalStateException("Inconsistent Sepolia block");
        }
        long mined = number(tx.get("blockNumber")).longValueExact();
        long head = number(rpc("eth_blockNumber")).longValueExact();
        if (head < mined) return null;
        String status = receipt.get("status").asString();
        if (!"0x1".equals(status) && !"0x0".equals(status)) throw new IllegalStateException("Invalid receipt");
        return new Evidence(number(tx.get("chainId")).longValueExact(), tx.get("from").asString(),
                tx.get("to").isNull() ? null : tx.get("to").asString(), number(tx.get("value")),
                tx.get("input").asString(), mined, blockHash,
                Instant.ofEpochSecond(number(block.get("timestamp")).longValueExact()),
                Math.toIntExact(head - mined + 1), "0x1".equals(status));
    }
}

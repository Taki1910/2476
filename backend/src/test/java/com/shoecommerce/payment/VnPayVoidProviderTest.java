package com.shoecommerce.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.InetSocketAddress;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Stream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;

import com.shoecommerce.platform.api.BusinessConflictException;
import com.shoecommerce.platform.api.InvalidRequestException;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

class VnPayVoidProviderTest {
    private final VnPayCrypto crypto = new VnPayCrypto("fixture-secret");
    private final ObjectMapper json = JsonMapper.builder().build();
    private final VnPayVoidProvider provider = new VnPayVoidProvider("TESTCODE", "https://provider.test/refund",
            "qa-user", "127.0.0.1", crypto, json, null);
    private final VoidProvider.Request request = new VoidProvider.Request("REQ123", "PAY123", "987654321",
            Instant.parse("2026-08-27T02:05:00Z"), 125_000, Instant.parse("2026-08-27T03:00:00Z"));
    private final VoidProvider.Request partial = new VoidProvider.Request("REQ124", request.originalMerchantReference(),
            request.originalProviderTransactionNo(), request.originalPaidAt(), request.amountVnd(), request.requestedAt(),
            VoidOperation.Kind.REFUND, VoidProvider.ReversalType.PARTIAL);

    @Test
    void signsFullReversalWithExactVndTimesOneHundred() {
        Map<String, String> fields = provider.signedRequest(request);

        assertThat(fields).containsEntry("vnp_Command", "refund")
                .containsEntry("vnp_TransactionType", "02")
                .containsEntry("vnp_Amount", "12500000")
                .containsEntry("vnp_TxnRef", "PAY123")
                .containsEntry("vnp_TransactionNo", "987654321")
                .containsEntry("vnp_TransactionDate", "20260827090500");
        assertThat(fields.get("vnp_SecureHash")).isEqualTo(
                "1aabeadfea8c49b1c8faef98f848e167c7fe771a4371f2e8c0502991bbdb9157274cac0cdf49acb220f3d143d97ad8e726f94f2cc8c2b33abe28b6e14dc27558");
    }

    @Test
    void signsRefundWithSelectedTypeAndVerifiesPartialSettlement() {
        var full = new VoidProvider.Request(partial.requestReference(), partial.originalMerchantReference(),
                partial.originalProviderTransactionNo(), partial.originalPaidAt(), partial.amountVnd(), partial.requestedAt(),
                VoidOperation.Kind.REFUND, VoidProvider.ReversalType.FULL);
        assertThat(provider.signedRequest(full)).containsEntry("vnp_TransactionType", "02")
                .containsEntry("vnp_OrderInfo", "Refund PAY123");
        assertThat(provider.signedRequest(partial)).containsEntry("vnp_TransactionType", "03")
                .containsEntry("vnp_OrderInfo", "Refund PAY123");
        var result = provider.verifiedResult(signed(partialResponse("00", "00")), partial);
        assertThat(result.outcome()).isEqualTo(VoidProvider.Outcome.SUCCEEDED);
        assertThat(result.providerTransactionNo()).isEqualTo("11223344");
    }

    @Test
    void exchangesSignedPartialAndFullRetryRequestsWithLoopbackProvider() throws Exception {
        var observed = new ConcurrentLinkedQueue<Map<String, String>>();
        HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/refund", exchange -> {
            try {
                var submitted = json.readValue(exchange.getRequestBody(), new TypeReference<Map<String, String>>() { });
                observed.add(submitted);
                String reference = submitted.get("vnp_RequestId");
                boolean rejected = "FULL1".equals(reference);
                var returned = response("00", rejected ? "09" : "00");
                for (String field : List.of("vnp_TxnRef", "vnp_Amount", "vnp_TransactionType", "vnp_OrderInfo")) {
                    returned.put(field, submitted.get(field));
                }
                returned.put("vnp_ResponseId", "PROVIDER" + reference);
                returned.put("vnp_TransactionNo", rejected ? "" : "9000" + observed.size());
                byte[] body = signed(returned).getBytes(StandardCharsets.UTF_8);
                exchange.sendResponseHeaders(200, body.length);
                exchange.getResponseBody().write(body);
            } finally {
                exchange.close();
            }
        });
        server.start();
        try {
            var transport = new VnPayVoidProvider("TESTCODE", "http://127.0.0.1:" + server.getAddress().getPort() + "/refund",
                    "qa-user", "127.0.0.1", crypto, json, HttpClient.newHttpClient());
            var first = transport.reverse(refundRequest("PART1", "PAY123", 20_000, VoidProvider.ReversalType.PARTIAL));
            var second = transport.reverse(refundRequest("PART2", "PAY123", 20_000, VoidProvider.ReversalType.PARTIAL));
            var failed = transport.reverse(refundRequest("FULL1", "FULLCAPTURE", 125_000, VoidProvider.ReversalType.FULL));
            var retried = transport.reverse(refundRequest("FULL2", "FULLCAPTURE", 125_000, VoidProvider.ReversalType.FULL));
            assertThat(List.of(first.outcome(), second.outcome(), failed.outcome(), retried.outcome())).containsExactly(
                    VoidProvider.Outcome.SUCCEEDED, VoidProvider.Outcome.SUCCEEDED,
                    VoidProvider.Outcome.DEFINITIVE_FAILED, VoidProvider.Outcome.SUCCEEDED);
            assertThat(first.providerTransactionNo()).isNotEqualTo(second.providerTransactionNo());
            assertThat(observed).extracting(body -> body.get("vnp_TransactionType")).containsExactly("03", "03", "02", "02");
            assertThat(observed).extracting(body -> body.get("vnp_TxnRef")).containsExactly("PAY123", "PAY123", "FULLCAPTURE", "FULLCAPTURE");
            assertThat(observed).extracting(body -> body.get("vnp_Amount")).containsExactly("2000000", "2000000", "12500000", "12500000");
            assertThat(observed).allSatisfy(body -> assertThat(crypto.verifies(VnPayVoidProvider.requestChecksum(body),
                    body.get("vnp_SecureHash"))).isTrue());
        } finally {
            server.stop(0);
        }
    }

    private VoidProvider.Request refundRequest(String requestId, String capture, long amount, VoidProvider.ReversalType type) {
        return new VoidProvider.Request(requestId, capture, request.originalProviderTransactionNo(), request.originalPaidAt(),
                amount, request.requestedAt(), VoidOperation.Kind.REFUND, type);
    }

    @Test
    void verifiesDetachedRefundWithoutTrustingAnUnsignedRequestReference() {
        var verifier = new VnPayDetachedRefundVerifier("TESTCODE", crypto, json);
        var fields = partialResponse("00", "00");
        fields.put("vnp_RequestId", "UNSIGNED");
        var evidence = verifier.verify(signed(fields));
        assertThat(evidence.captureReference()).isEqualTo("PAY123");
        assertThat(evidence.amount()).isEqualTo(125_000);
        assertThat(evidence.result().providerTransactionNo()).isEqualTo("11223344");

        fields.put("vnp_RequestId", "OTHER");
        assertThat(verifier.verify(signed(fields))).isEqualTo(evidence);
        assertThatThrownBy(() -> verifier.verify(signed(fields).replace("12500000", "12500100")))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> verifier.verify(signed(fields) + "{}"))
                .isInstanceOf(InvalidRequestException.class);
        assertThatThrownBy(() -> verifier.verify(signed(fields).replaceFirst("\\{", "{\"vnp_TxnRef\":\"PAY123\",")))
                .isInstanceOf(InvalidRequestException.class);
    }

    @ParameterizedTest
    @CsvSource({"vnp_Amount,12500001", "vnp_Message,embedded|delimiter", "vnp_TmnCode,WRONGCODE",
            "vnp_TransactionType,01", "vnp_TransactionStatus,05", "vnp_Command,querydr"})
    void rejectsSignedButIneligibleDetachedEvidence(String field, String value) {
        var verifier = new VnPayDetachedRefundVerifier("TESTCODE", crypto, json);
        var fields = partialResponse("00", "00");
        fields.put(field, value);
        assertThatThrownBy(() -> verifier.verify(signed(fields))).isInstanceOf(InvalidRequestException.class);
    }

    @ParameterizedTest
    @MethodSource("mismatchedRefundEvidence")
    void flagsSignedRefundEvidenceThatFailsVerification(String responseCode, String field, String value) {
        var fields = partialResponse(responseCode, "00");
        fields.put(field, value);
        assertReviewRequired(signed(fields));
    }

    private static Stream<Arguments> mismatchedRefundEvidence() {
        return Stream.of(
                Arguments.of("00", "vnp_ResponseCode", "unknown"),
                Arguments.of("00", "vnp_TmnCode", "OTHER"),
                Arguments.of("00", "vnp_Command", "querydr"),
                Arguments.of("00", "vnp_TxnRef", "OTHER"),
                Arguments.of("00", "vnp_Amount", "1"),
                Arguments.of("00", "vnp_TransactionType", "02"),
                Arguments.of("94", "vnp_TransactionType", "02"),
                Arguments.of("91", "vnp_Amount", "1"),
                Arguments.of("00", "vnp_TransactionStatus", "invalid"),
                Arguments.of("00", "vnp_TransactionNo", "0"),
                Arguments.of("94", "vnp_TransactionNo", "123abc"));
    }

    @ParameterizedTest
    @CsvSource({
        "91, '', '', DEFINITIVE_FAILED",
        "95, '09', '', DEFINITIVE_FAILED",
        "94, '05', '11223344', UNKNOWN",
        "99, '', '', UNKNOWN",
        "77, '', '', REVIEW_REQUIRED",
        "91, '00', '11223344', REVIEW_REQUIRED",
        "91, '07', '', REVIEW_REQUIRED"
    })
    void distinguishesFinalRejectionFromAmbiguousRefundEvidence(String code, String status, String transactionNo,
            VoidProvider.Outcome outcome) {
        var fields = partialResponse(code, status);
        fields.put("vnp_TransactionNo", transactionNo);
        var result = provider.verifiedResult(signed(fields), partial);
        assertThat(result.outcome()).isEqualTo(outcome);
        assertThat(result.providerTransactionNo()).isNull();
    }

    @Test
    void retainsBoundedDiagnosticsForInvalidSignatureAndMalformedRefundEvidence() {
        var fields = partialResponse("invalid".repeat(10), "bad".repeat(10));
        fields.put("vnp_ResponseId", "responsé".repeat(10));
        fields.put("vnp_SecureHash", "00".repeat(64));
        var result = assertReviewRequired(json.writeValueAsString(fields));
        assertThat(result.responseId()).hasSize(32).doesNotContain("é");
        assertThat(result.responseCode()).hasSize(8);
        assertThat(result.transactionStatus()).hasSize(8);
        assertReviewRequired("{");
        assertReviewRequired("null");
    }

    @Test
    void refusesUnavailableConfigurationBeforeRequest() {
        var unconfigured = new VnPayVoidProvider("TESTCODE", "https://provider.test/refund",
                "qa-user", "127.0.0.1", new VnPayCrypto(""), json, null);
        assertThatThrownBy(unconfigured::validatePreconditions).isInstanceOfSatisfying(BusinessConflictException.class,
                error -> assertThat(error.code()).isEqualTo("VNPAY_CONFIG_MISSING"));
    }

    private VoidProvider.Result assertReviewRequired(String body) {
        var result = provider.verifiedResult(body, partial);
        assertThat(result.outcome()).isEqualTo(VoidProvider.Outcome.REVIEW_REQUIRED);
        assertThat(result.evidenceHash()).isEqualTo(VnPayCrypto.sha256(body));
        assertThat(result.providerTransactionNo()).isNull();
        return result;
    }

    private String signed(Map<String, String> fields) {
        fields.put("vnp_SecureHash", crypto.hmac(VnPayVoidProvider.responseChecksum(fields)));
        return json.writeValueAsString(fields);
    }

    private static Map<String, String> partialResponse(String responseCode, String status) {
        var fields = response(responseCode, status);
        fields.put("vnp_TransactionType", "03");
        fields.put("vnp_OrderInfo", "Refund PAY123");
        return fields;
    }

    @Test
    void responseAcceptanceAndTransactionOutcomeAreDistinct() throws Exception {
        assertThat(VnPayVoidProvider.classify("00", "00")).isEqualTo(VoidProvider.Outcome.SUCCEEDED);
        assertThat(VnPayVoidProvider.classify("00", "05")).isEqualTo(VoidProvider.Outcome.UNKNOWN);
        assertThat(VnPayVoidProvider.classify("00", "02")).isEqualTo(VoidProvider.Outcome.DEFINITIVE_FAILED);
        assertThat(VnPayVoidProvider.classify("00", "07")).isEqualTo(VoidProvider.Outcome.REVIEW_REQUIRED);
        assertThat(VnPayVoidProvider.classify("94", "00")).isEqualTo(VoidProvider.Outcome.UNKNOWN);

        Map<String, String> response = response("00", "05");
        response.put("vnp_SecureHash", crypto.hmac(VnPayVoidProvider.responseChecksum(response)));
        VoidProvider.Result result = provider.verifiedResult(json.writeValueAsString(response), request);
        assertThat(result.outcome()).isEqualTo(VoidProvider.Outcome.UNKNOWN);
    }

    @Test
    void rejectsUnauthenticatedOrMismatchedEvidence() throws Exception {
        Map<String, String> response = response("00", "00");
        response.put("vnp_SecureHash", "00".repeat(64));
        assertThatThrownBy(() -> provider.verifiedResult(json.writeValueAsString(response), request))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("signature");

        response.put("vnp_Amount", "12499900");
        response.put("vnp_SecureHash", crypto.hmac(VnPayVoidProvider.responseChecksum(response)));
        assertThatThrownBy(() -> provider.verifiedResult(json.writeValueAsString(response), request))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("match");
    }

    @Test
    void handlesSignedNonSuccessWithoutAmountAndRejectsZeroTxNoOnSuccess() throws Exception {
        Map<String, String> duplicate = response("94", "");
        duplicate.put("vnp_Amount", "");
        duplicate.put("vnp_TransactionNo", "");
        duplicate.put("vnp_SecureHash", crypto.hmac(VnPayVoidProvider.responseChecksum(duplicate)));
        assertThat(provider.verifiedResult(json.writeValueAsString(duplicate), request).outcome())
                .isEqualTo(VoidProvider.Outcome.UNKNOWN);

        Map<String, String> rejected = response("91", "");
        rejected.put("vnp_Amount", "");
        rejected.put("vnp_TransactionNo", "");
        rejected.put("vnp_SecureHash", crypto.hmac(VnPayVoidProvider.responseChecksum(rejected)));
        var failure = provider.verifiedResult(json.writeValueAsString(rejected), request);
        assertThat(failure.outcome()).isEqualTo(VoidProvider.Outcome.DEFINITIVE_FAILED);
        assertThat(failure.providerTransactionNo()).isNull();

        Map<String, String> failed = response("00", "02");
        failed.put("vnp_TransactionNo", "0");
        failed.put("vnp_SecureHash", crypto.hmac(VnPayVoidProvider.responseChecksum(failed)));
        var failedResult = provider.verifiedResult(json.writeValueAsString(failed), request);
        assertThat(failedResult.outcome()).isEqualTo(VoidProvider.Outcome.DEFINITIVE_FAILED);
        assertThat(failedResult.providerTransactionNo()).isNull();

        Map<String, String> zeroTx = response("00", "00");
        zeroTx.put("vnp_TransactionNo", "0");
        zeroTx.put("vnp_SecureHash", crypto.hmac(VnPayVoidProvider.responseChecksum(zeroTx)));
        assertThatThrownBy(() -> provider.verifiedResult(json.writeValueAsString(zeroTx), request))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("VNPAY reversal response could not be verified");
    }

    private static Map<String, String> response(String responseCode, String status) {
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("vnp_ResponseId", "RESP123"); fields.put("vnp_Command", "refund");
        fields.put("vnp_ResponseCode", responseCode); fields.put("vnp_Message", "accepted");
        fields.put("vnp_TmnCode", "TESTCODE"); fields.put("vnp_TxnRef", "PAY123");
        fields.put("vnp_Amount", "12500000"); fields.put("vnp_BankCode", "NCB");
        fields.put("vnp_PayDate", "20260827101000"); fields.put("vnp_TransactionNo", "11223344");
        fields.put("vnp_TransactionType", "02"); fields.put("vnp_TransactionStatus", status);
        fields.put("vnp_OrderInfo", "Void PAY123");
        return fields;
    }
}

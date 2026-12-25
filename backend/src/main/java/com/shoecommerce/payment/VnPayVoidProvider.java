package com.shoecommerce.payment;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import com.shoecommerce.platform.api.BusinessConflictException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@Component
@Profile("!test & !demo")
final class VnPayVoidProvider implements VoidProvider {
    private static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");
    private static final String VERSION = "2.1.0";
    private static final String COMMAND = "refund";

    private final String tmnCode;
    private final String apiUrl;
    private final String createBy;
    private final String serverIp;
    private final VnPayCrypto crypto;
    private final ObjectMapper json;
    private final HttpClient http;

    @Autowired
    VnPayVoidProvider(@Value("${payment.vnpay.tmn-code:}") String tmnCode,
            @Value("${payment.vnpay.api-url:https://sandbox.vnpayment.vn/merchant_webapi/api/transaction}") String apiUrl,
            @Value("${payment.vnpay.refund-create-by:shoe-commerce}") String createBy,
            @Value("${payment.vnpay.server-ip:127.0.0.1}") String serverIp,
            VnPayCrypto crypto, ObjectMapper json) {
        this(tmnCode, apiUrl, createBy, serverIp, crypto, json,
                HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build());
    }

    VnPayVoidProvider(String tmnCode, String apiUrl, String createBy, String serverIp,
            VnPayCrypto crypto, ObjectMapper json, HttpClient http) {
        this.tmnCode = tmnCode.trim(); this.apiUrl = apiUrl.trim(); this.createBy = createBy.trim();
        this.serverIp = serverIp.trim(); this.crypto = crypto; this.json = json; this.http = http;
    }

    @Override
    public Result reverse(Request request) {
        try {
            Map<String, String> payload = signedRequest(request);
            HttpRequest httpRequest = HttpRequest.newBuilder(URI.create(apiUrl))
                    .timeout(Duration.ofSeconds(20))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload)))
                    .build();
            HttpResponse<String> response = http.send(httpRequest, HttpResponse.BodyHandlers.ofString());
            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                throw new IllegalStateException("VNPAY reversal HTTP status is indeterminate");
            }
            return verifiedResult(response.body(), request);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("VNPAY reversal was interrupted", exception);
        } catch (Exception exception) {
            throw exception instanceof RuntimeException runtime ? runtime
                    : new IllegalStateException("VNPAY reversal outcome is unknown", exception);
        }
    }

    Map<String, String> signedRequest(Request request) {
        validatePreconditions();
        long providerAmount = Math.multiplyExact(request.amountVnd(), 100L);
        if (request.amountVnd() <= 0 || request.originalPaidAt() == null
                || request.originalProviderTransactionNo() == null || request.originalProviderTransactionNo().isBlank()) {
            throw new IllegalArgumentException("VNPAY reversal request is incomplete");
        }
        Map<String, String> fields = new LinkedHashMap<>();
        fields.put("vnp_RequestId", request.requestReference());
        fields.put("vnp_Version", VERSION);
        fields.put("vnp_Command", COMMAND);
        fields.put("vnp_TmnCode", tmnCode);
        fields.put("vnp_TransactionType", request.reversalType().vnpCode());
        fields.put("vnp_TxnRef", request.originalMerchantReference());
        fields.put("vnp_Amount", Long.toString(providerAmount));
        fields.put("vnp_TransactionNo", request.originalProviderTransactionNo());
        fields.put("vnp_TransactionDate", format(request.originalPaidAt()));
        fields.put("vnp_CreateBy", createBy);
        fields.put("vnp_CreateDate", format(request.requestedAt()));
        fields.put("vnp_IpAddr", serverIp);
        String operation = request.operationKind() == VoidOperation.Kind.REFUND ? "Refund " : "Void ";
        fields.put("vnp_OrderInfo", operation + request.originalMerchantReference());
        fields.put("vnp_SecureHash", crypto.hmac(requestChecksum(fields)));
        return fields;
    }

    Result verifiedResult(String body, Request request) {
        Map<String, String> fields = new LinkedHashMap<>();
        try {
            JsonNode root = json.readTree(body);
            if (root == null || !root.isObject()) throw new IllegalArgumentException("Invalid VNPAY reversal response");
            return readResult(root, request, fields);
        } catch (JacksonException | IllegalArgumentException exception) {
            if (request.operationKind() != VoidOperation.Kind.REFUND) throw exception;
            return new Result(Outcome.REVIEW_REQUIRED, diagnostic(fields.get("vnp_ResponseId"), 32),
                    diagnostic(fields.get("vnp_ResponseCode"), 8), diagnostic(fields.get("vnp_TransactionStatus"), 8),
                    null, VnPayCrypto.sha256(body == null ? "" : body));
        }
    }

    private Result readResult(JsonNode root, Request request, Map<String, String> fields) {
        readResponseFields(root, fields);
        String supplied = text(root, "vnp_SecureHash");
        if (!crypto.verifies(responseChecksum(fields), supplied)) {
            throw new IllegalArgumentException("Invalid VNPAY reversal signature");
        }
        String responseCode = fields.get("vnp_ResponseCode");
        if (!responseCode.matches("\\d{2}")) {
            throw new IllegalArgumentException("Invalid VNPAY reversal response code");
        }
        String digest = VnPayCrypto.sha256(responseChecksum(fields));
        String status = fields.get("vnp_TransactionStatus");
        String transactionNo = VnPayCrypto.transactionNumber(fields.get("vnp_TransactionNo"));
        boolean refund = request.operationKind() == VoidOperation.Kind.REFUND;
        if (!"00".equals(responseCode)) {
            if ((!fields.get("vnp_TmnCode").isEmpty() && !tmnCode.equals(fields.get("vnp_TmnCode")))
                    || (!fields.get("vnp_Command").isEmpty() && !COMMAND.equals(fields.get("vnp_Command")))
                    || (!fields.get("vnp_TxnRef").isEmpty()
                            && !request.originalMerchantReference().equals(fields.get("vnp_TxnRef")))) {
                throw new IllegalArgumentException("VNPAY reversal response does not match the request");
            }
            if (refund) {
                validateRefundRejection(request, fields, status, transactionNo);
                Outcome outcome = classifyRefundRejection(responseCode, status, transactionNo);
                return new Result(outcome, diagnostic(fields.get("vnp_ResponseId"), 32), responseCode, status, null, digest);
            }
            return new Result(classify(responseCode, status), fields.get("vnp_ResponseId"), responseCode,
                    status, transactionNo, digest);
        }
        long providerAmount;
        try {
            providerAmount = Long.parseLong(fields.get("vnp_Amount"));
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException("VNPAY reversal response does not match the request", exception);
        }
        if (!tmnCode.equals(fields.get("vnp_TmnCode"))
                || !COMMAND.equals(fields.get("vnp_Command"))
                || !request.reversalType().vnpCode().equals(fields.get("vnp_TransactionType"))
                || !request.originalMerchantReference().equals(fields.get("vnp_TxnRef"))
                || Math.multiplyExact(request.amountVnd(), 100L) != providerAmount) {
            throw new IllegalArgumentException("VNPAY reversal response does not match the request");
        }
        if (!status.matches("\\d{2}")
                || (transactionNo != null && !transactionNo.matches("\\d{1,32}"))
                || ("00".equals(status) && transactionNo == null)) {
            throw new IllegalArgumentException("VNPAY reversal response could not be verified");
        }
        return result(fields, responseCode, status, transactionNo, digest, refund);
    }

    private static void validateRefundRejection(Request request, Map<String, String> fields,
            String status, String transactionNo) {
        String amount = fields.get("vnp_Amount");
        String type = fields.get("vnp_TransactionType");
        if ((!type.isEmpty() && !type.equals(request.reversalType().vnpCode()))
                || (!amount.isEmpty() && Long.parseLong(amount) != Math.multiplyExact(request.amountVnd(), 100L))
                || (!status.isEmpty() && !status.matches("\\d{2}"))
                || (transactionNo != null && !transactionNo.matches("\\d{1,32}"))) {
            throw new IllegalArgumentException("VNPAY reversal response does not match the request");
        }
    }

    private static Result result(Map<String, String> fields, String responseCode, String status,
            String transactionNo, String digest, boolean refund) {
        String responseId = fields.get("vnp_ResponseId");
        return new Result(classify(responseCode, status), refund ? diagnostic(responseId, 32) : responseId,
                responseCode, status, transactionNo, digest);
    }

    private static Outcome classifyRefundRejection(String code, String status, String transactionNo) {
        if ("01".equals(status) || "05".equals(status) || "06".equals(status)) return Outcome.UNKNOWN;
        if (!status.isEmpty() && !"00".equals(status) && !"02".equals(status) && !"09".equals(status)) {
            return Outcome.REVIEW_REQUIRED;
        }
        // A rejection that also supplies a successful transaction needs manual correlation.
        if ("00".equals(status) && transactionNo != null) return Outcome.REVIEW_REQUIRED;
        return switch (code) {
            case "02", "03", "91", "93", "95" -> Outcome.DEFINITIVE_FAILED;
            case "08", "16", "94", "99" -> Outcome.UNKNOWN;
            default -> Outcome.REVIEW_REQUIRED;
        };
    }

    private static String diagnostic(String value, int limit) {
        if (value == null) return null;
        String printable = value.replaceAll("[^ -~]", "");
        return printable.substring(0, Math.min(limit, printable.length()));
    }

    static Outcome classify(String responseCode, String status) {
        if ("00".equals(responseCode)) {
            return switch (status) {
                case "00" -> Outcome.SUCCEEDED;
                case "01", "05", "06" -> Outcome.UNKNOWN;
                case "02", "09" -> Outcome.DEFINITIVE_FAILED;
                default -> Outcome.REVIEW_REQUIRED;
            };
        }
        if ("94".equals(responseCode) || "99".equals(responseCode)) return Outcome.UNKNOWN;
        return Outcome.DEFINITIVE_FAILED;
    }

    static String requestChecksum(Map<String, String> f) {
        return String.join("|", f.get("vnp_RequestId"), f.get("vnp_Version"), f.get("vnp_Command"),
                f.get("vnp_TmnCode"), f.get("vnp_TransactionType"), f.get("vnp_TxnRef"), f.get("vnp_Amount"),
                f.get("vnp_TransactionNo"), f.get("vnp_TransactionDate"), f.get("vnp_CreateBy"),
                f.get("vnp_CreateDate"), f.get("vnp_IpAddr"), f.get("vnp_OrderInfo"));
    }

    static String responseChecksum(Map<String, String> f) {
        return String.join("|", f.get("vnp_ResponseId"), f.get("vnp_Command"), f.get("vnp_ResponseCode"),
                f.get("vnp_Message"), f.get("vnp_TmnCode"), f.get("vnp_TxnRef"), f.get("vnp_Amount"),
                f.get("vnp_BankCode"), f.get("vnp_PayDate"), f.get("vnp_TransactionNo"),
                f.get("vnp_TransactionType"), f.get("vnp_TransactionStatus"), f.get("vnp_OrderInfo"));
    }

    static void readResponseFields(JsonNode root, Map<String, String> fields) {
        for (String key : new String[] {"vnp_ResponseId", "vnp_Command", "vnp_ResponseCode", "vnp_Message",
                "vnp_TmnCode", "vnp_TxnRef", "vnp_Amount", "vnp_BankCode", "vnp_PayDate",
                "vnp_TransactionNo", "vnp_TransactionType", "vnp_TransactionStatus", "vnp_OrderInfo"}) {
            JsonNode value = root.get(key);
            fields.put(key, value == null || value.isNull() ? "" : value.asString());
        }
    }

    @Override
    public void validatePreconditions() {
        if (!tmnCode.matches("[A-Za-z0-9]{1,32}") || apiUrl.isEmpty() || createBy.isEmpty() || serverIp.isEmpty()) {
            throw new BusinessConflictException("VNPAY_CONFIG_MISSING", "VNPAY reversal is not configured.");
        }
        try {
            HttpRequest.newBuilder(URI.create(apiUrl));
            crypto.requireSigningSecret();
        } catch (IllegalArgumentException | PaymentProviderUnavailableException exception) {
            throw new BusinessConflictException("VNPAY_CONFIG_MISSING", "VNPAY reversal is not configured.");
        }
    }
    private static String format(Instant value) { return DATE_TIME.format(value.atZone(VnPayPaymentProvider.VNPAY_ZONE)); }
    private static String text(JsonNode root, String key) { JsonNode value = root.get(key); return value == null ? null : value.asString(); }
}

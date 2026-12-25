package com.shoecommerce.payment;

import java.util.LinkedHashMap;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.shoecommerce.platform.api.InvalidRequestException;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.ObjectReader;

@Component
final class VnPayDetachedRefundVerifier {
    private final String merchantCode;
    private final VnPayCrypto crypto;
    private final ObjectReader json;

    VnPayDetachedRefundVerifier(@Value("${payment.vnpay.tmn-code:}") String merchantCode,
            VnPayCrypto crypto, ObjectMapper mapper) {
        this.merchantCode = merchantCode.trim();
        this.crypto = crypto;
        json = mapper.reader().with(DeserializationFeature.FAIL_ON_READING_DUP_TREE_KEY,
                DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    Evidence verify(String body) {
        if (body == null || body.isBlank() || body.length() > 8192) throw invalidEvidence();
        try {
            JsonNode root = json.readTree(body);
            if (root == null || !root.isObject()) throw invalidEvidence();
            var fields = new LinkedHashMap<String, String>();
            VnPayVoidProvider.readResponseFields(root, fields);
            String canonical = VnPayVoidProvider.responseChecksum(fields);
            if (fields.values().stream().anyMatch(value -> value.contains("|"))
                    || !crypto.verifies(canonical, root.path("vnp_SecureHash").asString())
                    || !merchantCode.matches("[A-Za-z0-9]{1,32}")
                    || !merchantCode.equals(fields.get("vnp_TmnCode"))
                    || !"refund".equals(fields.get("vnp_Command"))
                    || !"00".equals(fields.get("vnp_ResponseCode"))) {
                throw invalidEvidence();
            }

            String captureReference = fields.get("vnp_TxnRef");
            String responseId = fields.get("vnp_ResponseId");
            String transactionNo = VnPayCrypto.transactionNumber(fields.get("vnp_TransactionNo"));
            String type = fields.get("vnp_TransactionType");
            String status = fields.get("vnp_TransactionStatus");
            var outcome = VnPayVoidProvider.classify("00", status);
            if (!captureReference.matches("[A-Za-z0-9._-]{1,100}") || !responseId.matches("[A-Za-z0-9]{1,32}")
                    || !type.matches("02|03") || !fields.get("vnp_Amount").matches("[0-9]{3,19}")
                    || (transactionNo != null && !transactionNo.matches("[0-9]{1,32}"))
                    || (outcome == VoidProvider.Outcome.SUCCEEDED && transactionNo == null)
                    || (outcome != VoidProvider.Outcome.SUCCEEDED && outcome != VoidProvider.Outcome.DEFINITIVE_FAILED)) {
                throw invalidEvidence();
            }
            long amount = Long.parseLong(fields.get("vnp_Amount"));
            if (amount <= 0 || amount % 100 != 0) throw invalidEvidence();
            var result = new VoidProvider.Result(outcome, responseId, "00", status, transactionNo,
                    VnPayCrypto.sha256(canonical));
            // vnp_ResponseId is issued by VNPAY. A detached response does not sign the merchant's request ID.
            return new Evidence(merchantCode, captureReference, type, amount / 100, result);
        } catch (JacksonException | NumberFormatException error) {
            throw invalidEvidence();
        }
    }

    private static InvalidRequestException invalidEvidence() {
        return new InvalidRequestException("INVALID_REFUND_RECONCILIATION_EVIDENCE",
                "A signed, definitive VNPAY refund response is required.");
    }

    record Evidence(String merchantCode, String captureReference, String transactionType,
            long amount, VoidProvider.Result result) { }
}

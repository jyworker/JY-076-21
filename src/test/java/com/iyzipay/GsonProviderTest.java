package com.iyzipay;

import com.iyzipay.model.Address;
import com.iyzipay.model.BasketItem;
import com.iyzipay.model.Buyer;
import com.iyzipay.model.PaymentCard;
import com.iyzipay.request.CreatePaymentRequest;
import com.iyzipay.request.CreateRefundRequest;
import org.junit.Test;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.Assert.*;

public class GsonProviderTest {

    @Test
    public void should_produce_deterministic_json_for_payment_request() {
        CreatePaymentRequest request1 = buildFullPaymentRequest();
        CreatePaymentRequest request2 = buildFullPaymentRequest();

        String json1 = GsonProvider.toJson(request1);
        String json2 = GsonProvider.toJson(request2);

        assertEquals("相同请求对象应产生完全一致的 JSON", json1, json2);

        for (int i = 0; i < 100; i++) {
            CreatePaymentRequest r = buildFullPaymentRequest();
            assertEquals("重复序列化应完全一致", json1, GsonProvider.toJson(r));
        }
    }

    @Test
    public void should_produce_deterministic_json_for_refund_request() {
        CreateRefundRequest request1 = buildRefundRequest();
        CreateRefundRequest request2 = buildRefundRequest();

        String json1 = GsonProvider.toJson(request1);
        String json2 = GsonProvider.toJson(request2);

        assertEquals("相同退款请求应产生完全一致的 JSON", json1, json2);
    }

    @Test
    public void should_sort_json_fields_alphabetically() {
        CreatePaymentRequest request = buildFullPaymentRequest();
        String json = GsonProvider.toJson(request);

        assertFieldOrder(json, "basketId", "basketItems");
        assertFieldOrder(json, "billingAddress", "buyer");
        assertFieldOrder(json, "buyer", "callbackUrl");
        assertFieldOrder(json, "paidPrice", "paymentCard");
        assertFieldOrder(json, "paymentChannel", "paymentGroup");
    }

    @Test
    public void should_format_bigdecimal_consistently() {
        String[] variants = {"1", "1.0", "1.00", "1.000", "0001.0000"};
        for (String v : variants) {
            CreateRefundRequest req = new CreateRefundRequest();
            req.setPrice(new BigDecimal(v));
            req.setPaymentTransactionId("txn_123");
            String json = GsonProvider.toJson(req);
            assertTrue("BigDecimal(" + v + ") 应格式化为 1.0，实际: " + json,
                    json.contains("\"price\":\"1.0\"") || json.contains("\"price\":1.0"));
        }

        CreatePaymentRequest req = buildFullPaymentRequest();
        req.setPrice(new BigDecimal("100.00000"));
        req.setPaidPrice(new BigDecimal("00110.5000"));
        String json = GsonProvider.toJson(req);
        assertTrue("价格 100.00000 应格式化为 100.0: " + json, json.contains("100.0"));
        assertTrue("价格 00110.5000 应格式化为 110.5: " + json, json.contains("110.5"));
    }

    @Test
    public void should_sort_map_keys_alphabetically() {
        Map<String, String> metadata1 = new LinkedHashMap<String, String>();
        metadata1.put("zebra", "z");
        metadata1.put("apple", "a");
        metadata1.put("mango", "m");

        Map<String, String> metadata2 = new LinkedHashMap<String, String>();
        metadata2.put("apple", "a");
        metadata2.put("mango", "m");
        metadata2.put("zebra", "z");

        PaymentCard card1 = buildPaymentCard();
        card1.setMetadata(metadata1);
        PaymentCard card2 = buildPaymentCard();
        card2.setMetadata(metadata2);

        String json1 = GsonProvider.toJson(card1);
        String json2 = GsonProvider.toJson(card2);

        assertEquals("不同插入顺序的 Map 应产生相同 JSON", json1, json2);

        int appleIdx = json1.indexOf("apple");
        int mangoIdx = json1.indexOf("mango");
        int zebraIdx = json1.indexOf("zebra");
        assertTrue("apple 应在 mango 之前", appleIdx < mangoIdx);
        assertTrue("mango 应在 zebra 之前", mangoIdx < zebraIdx);
    }

    @Test
    public void should_exclude_null_values() {
        CreatePaymentRequest request = new CreatePaymentRequest();
        request.setLocale("tr");
        request.setConversationId("conv_123");
        request.setPrice(new BigDecimal("100.0"));

        String json = GsonProvider.toJson(request);

        assertFalse("null 字段 billingAddress 不应出现在 JSON: " + json,
                json.contains("billingAddress"));
        assertFalse("null 字段 shippingAddress 不应出现在 JSON: " + json,
                json.contains("shippingAddress"));
        assertFalse("null 字段 buyer 不应出现在 JSON: " + json,
                json.contains("\"buyer\""));
    }

    @Test
    public void should_exclude_primitive_default_false_boolean() {
        BasketItem item = new BasketItem();
        item.setId("item_1");
        item.setName("Test Item");
        item.setPrice(new BigDecimal("10.0"));
        item.setItemType("VIRTUAL");
        item.setChargedFromMerchant(false);

        String json = GsonProvider.toJson(item);

        assertFalse("默认值 false 的 boolean chargedFromMerchant 不应出现在 JSON: " + json,
                json.contains("chargedFromMerchant"));

        item.setChargedFromMerchant(true);
        json = GsonProvider.toJson(item);
        assertTrue("设置为 true 的 chargedFromMerchant 应出现在 JSON",
                json.contains("\"chargedFromMerchant\":true"));
    }

    @Test
    public void should_exclude_primitive_default_zero_integers() {
        PaymentCard card = buildPaymentCard();
        card.setRegisterCard(0);
        String json = GsonProvider.toJson(card);
        assertFalse("默认值 0 的 registerCard 不应出现在 JSON: " + json,
                json.contains("\"registerCard\""));

        card.setRegisterCard(1);
        json = GsonProvider.toJson(card);
        assertTrue("设置为 1 的 registerCard 应出现在 JSON",
                json.contains("\"registerCard\":1"));
    }

    @Test
    public void should_signature_be_consistent_across_threads() throws Exception {
        final int threadCount = 50;
        final int iterations = 200;
        final ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch endLatch = new CountDownLatch(threadCount);
        final AtomicInteger mismatchCount = new AtomicInteger(0);
        final Set<String> signatures = Collections.synchronizedSet(new HashSet<String>());

        final CreatePaymentRequest baseRequest = buildFullPaymentRequest();
        final String path = "/payment/auth";
        final String apiKey = "test_api_key";
        final String secretKey = "test_secret_key";
        final String randomKey = UUID.randomUUID().toString();

        final String baseline = IyziAuthV2Generator.generateAuthContent(
                path, apiKey, secretKey, randomKey, deepCopyPaymentRequest(baseRequest));

        for (int t = 0; t < threadCount; t++) {
            executor.submit(new Callable<Void>() {
                @Override
                public Void call() throws Exception {
                    startLatch.await();
                    try {
                        for (int i = 0; i < iterations; i++) {
                            CreatePaymentRequest r = deepCopyPaymentRequest(baseRequest);
                            String sig = IyziAuthV2Generator.generateAuthContent(
                                    path, apiKey, secretKey, randomKey, r);
                            signatures.add(sig);
                            if (!baseline.equals(sig)) {
                                mismatchCount.incrementAndGet();
                            }
                        }
                    } finally {
                        endLatch.countDown();
                    }
                    return null;
                }
            });
        }

        startLatch.countDown();
        assertTrue("测试应在合理时间内完成", endLatch.await(60, TimeUnit.SECONDS));
        executor.shutdown();

        assertEquals("并发下签名不匹配次数应为 0，实际: " + mismatchCount.get()
                        + "，不同签名数: " + signatures.size()
                        + "，示例基线: " + baseline
                        + (signatures.size() > 1 ? "，其他签名示例: " + getOtherSignature(signatures, baseline) : ""),
                0, mismatchCount.get());
        assertEquals("并发下所有签名应完全相同", 1, signatures.size());
    }

    @Test
    public void should_signature_and_body_use_identical_serialization() {
        CreatePaymentRequest request = buildFullPaymentRequest();
        String path = "/payment/auth";
        String apiKey = "api_key";
        String secretKey = "secret";
        String random = "random_string";

        String authContent = IyziAuthV2Generator.generateAuthContent(path, apiKey, secretKey, random, request);
        String decodedAuth = DigestHelper.decodeString(authContent);
        assertNotNull("解码认证内容不应为空", decodedAuth);

        String body = GsonProvider.toJson(request);

        assertTrue("认证格式应包含 apiKey 前缀: " + decodedAuth,
                decodedAuth.startsWith("apiKey:" + apiKey));
        assertTrue("认证格式应包含 randomKey: " + decodedAuth,
                decodedAuth.contains("&randomKey:" + random));
        assertTrue("认证格式应包含 &signature: 前缀: " + decodedAuth,
                decodedAuth.contains("&signature:"));

        CreatePaymentRequest reqA = deepCopyPaymentRequest(request);
        CreatePaymentRequest reqB = deepCopyPaymentRequest(request);
        String sig1 = IyziAuthV2Generator.generateAuthContent(path, apiKey, secretKey, random, reqA);
        String sig2 = IyziAuthV2Generator.generateAuthContent(path, apiKey, secretKey, random, reqB);
        assertEquals("相同 body 应产生相同签名（证明序列化一致性）", sig1, sig2);
    }

    @Test
    public void should_nested_objects_fields_be_sorted() {
        CreatePaymentRequest request = buildFullPaymentRequest();
        String json = GsonProvider.toJson(request);

        int buyerIdx = json.indexOf("\"buyer\"");
        assertTrue("应包含 buyer 字段", buyerIdx > 0);
        String buyerSection = json.substring(buyerIdx);

        int cityIdx = buyerSection.indexOf("city");
        int countryIdx = buyerSection.indexOf("country");
        int emailIdx = buyerSection.indexOf("email");
        int idIdx = buyerSection.indexOf("\"id\"");
        int gsmIdx = buyerSection.indexOf("gsmNumber");

        assertTrue("city 应在 country 之前", cityIdx < countryIdx);
        assertTrue("country 应在 email 之前", countryIdx < emailIdx);
        assertTrue("gsmNumber 应在 id 之前", gsmIdx < idIdx);
    }

    @Test
    public void should_basket_items_array_preserve_order_but_fields_sorted() {
        CreatePaymentRequest request = buildFullPaymentRequest();
        String json = GsonProvider.toJson(request);

        String item1Id = "\"" + request.getBasketItems().get(0).getId() + "\"";
        String item2Id = "\"" + request.getBasketItems().get(1).getId() + "\"";
        String item3Id = "\"" + request.getBasketItems().get(2).getId() + "\"";

        int idx1 = json.indexOf(item1Id);
        int idx2 = json.indexOf(item2Id);
        int idx3 = json.indexOf(item3Id);

        assertTrue("basketItems 数组顺序应保持: item1 在 item2 前", idx1 < idx2);
        assertTrue("basketItems 数组顺序应保持: item2 在 item3 前", idx2 < idx3);

        for (BasketItem item : request.getBasketItems()) {
            String itemJson = GsonProvider.toJson(item);
            int category1Idx = itemJson.indexOf("category1");
            int idIdx2 = itemJson.indexOf("\"id\"");
            int nameIdx = itemJson.indexOf("name");
            int priceIdx = itemJson.indexOf("price");
            assertTrue("BasketItem: category1 在 id 前", category1Idx < idIdx2);
            assertTrue("BasketItem: id 在 name 前", idIdx2 < nameIdx);
            assertTrue("BasketItem: name 在 price 前", nameIdx < priceIdx);
        }
    }

    @Test
    public void should_gson_provider_be_thread_safe_for_serialization() throws Exception {
        final int threadCount = 32;
        final int iterations = 500;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch latch = new CountDownLatch(threadCount);
        final AtomicInteger errors = new AtomicInteger(0);
        final Set<String> results = Collections.synchronizedSet(new HashSet<String>());

        final CreatePaymentRequest template = buildFullPaymentRequest();

        for (int t = 0; t < threadCount; t++) {
            executor.submit(new Runnable() {
                @Override
                public void run() {
                    try {
                        for (int i = 0; i < iterations; i++) {
                            CreatePaymentRequest r = deepCopyPaymentRequest(template);
                            String s = GsonProvider.toJson(r);
                            results.add(s);
                        }
                    } catch (Exception e) {
                        errors.incrementAndGet();
                    } finally {
                        latch.countDown();
                    }
                }
            });
        }

        assertTrue(latch.await(30, TimeUnit.SECONDS));
        executor.shutdown();

        assertEquals("并发序列化不应有异常", 0, errors.get());
        assertEquals("所有序列化结果应一致，发现 " + results.size() + " 种不同结果",
                1, results.size());
    }

    private static CreatePaymentRequest buildFullPaymentRequest() {
        CreatePaymentRequest request = new CreatePaymentRequest();
        request.setLocale("tr");
        request.setConversationId("123456789");
        request.setPrice(new BigDecimal("100.00"));
        request.setPaidPrice(new BigDecimal("110.00"));
        request.setInstallment(1);
        request.setBasketId("B67832");
        request.setPaymentChannel("WEB");
        request.setPaymentGroup("PRODUCT");
        request.setPaymentSource("mobile_sdk");
        request.setCurrency("TRY");
        request.setPosOrderId("POS123");
        request.setConnectorName("connector_1");
        request.setCallbackUrl("https://www.merchant.com/callback");
        request.setGsmNumber("+905000000000");

        PaymentCard paymentCard = buildPaymentCard();
        request.setPaymentCard(paymentCard);

        Buyer buyer = new Buyer();
        buyer.setId("BY789");
        buyer.setName("John");
        buyer.setSurname("Doe");
        buyer.setIdentityNumber("12345678912");
        buyer.setEmail("johndoe@iyzico.com");
        buyer.setGsmNumber("+905350000000");
        buyer.setRegistrationDate("2015-09-18 11:22:33");
        buyer.setLastLoginDate("2016-05-12 08:45:11");
        buyer.setRegistrationAddress("Yukarı Dudullu Cad. No:23");
        buyer.setCity("Istanbul");
        buyer.setCountry("Turkey");
        buyer.setZipCode("34540");
        buyer.setIp("85.34.78.112");
        request.setBuyer(buyer);

        Address shipping = new Address();
        shipping.setAddress("Yukarı Dudullu Cad. No:23");
        shipping.setZipCode("34540");
        shipping.setContactName("Jane Doe");
        shipping.setCity("Istanbul");
        shipping.setCountry("Turkey");
        request.setShippingAddress(shipping);

        Address billing = new Address();
        billing.setAddress("Yukarı Dudullu Cad. No:23");
        billing.setZipCode("34540");
        billing.setContactName("Jane Doe");
        billing.setCity("Istanbul");
        billing.setCountry("Turkey");
        request.setBillingAddress(billing);

        List<BasketItem> basketItems = new ArrayList<BasketItem>();
        BasketItem item1 = new BasketItem();
        item1.setId("BI101");
        item1.setPrice(new BigDecimal("0.3"));
        item1.setName("Game");
        item1.setCategory1("Game");
        item1.setCategory2("Game Download");
        item1.setItemType("VIRTUAL");
        basketItems.add(item1);

        BasketItem item2 = new BasketItem();
        item2.setId("BI102");
        item2.setPrice(new BigDecimal("0.5"));
        item2.setName("Laptop");
        item2.setCategory1("Electronics");
        item2.setCategory2("Computer");
        item2.setItemType("PHYSICAL");
        item2.setSubMerchantKey("subMerchantKey");
        item2.setSubMerchantPrice(new BigDecimal("0.47"));
        basketItems.add(item2);

        BasketItem item3 = new BasketItem();
        item3.setId("BI103");
        item3.setPrice(new BigDecimal("0.2"));
        item3.setName("Sukru Yasar Burak Ergun");
        item3.setCategory1("Collectibles");
        item3.setCategory2("Other");
        item3.setItemType("PHYSICAL");
        item3.setChargedFromMerchant(true);
        basketItems.add(item3);

        request.setBasketItems(basketItems);
        return request;
    }

    private static PaymentCard buildPaymentCard() {
        PaymentCard card = new PaymentCard();
        card.setCardHolderName("John Doe");
        card.setCardNumber("5528790000000008");
        card.setExpireMonth("12");
        card.setExpireYear("2030");
        card.setCvc("123");
        card.setRegisterCard(0);
        card.setCardAlias("My Card");
        card.setRegisterConsumerCard(false);
        Map<String, String> meta = new HashMap<String, String>();
        meta.put("session_key", "abc123");
        meta.put("user_agent", "Mozilla/5.0");
        meta.put("order_note", "gift wrapped");
        card.setMetadata(meta);
        return card;
    }

    private static CreateRefundRequest buildRefundRequest() {
        CreateRefundRequest request = new CreateRefundRequest();
        request.setLocale("tr");
        request.setConversationId("123456789");
        request.setPaymentTransactionId("1");
        request.setPrice(new BigDecimal("0.5"));
        request.setCurrency("TRY");
        request.setIp("85.34.78.112");
        return request;
    }

    private static CreatePaymentRequest deepCopyPaymentRequest(CreatePaymentRequest src) {
        String json = GsonProvider.toJson(src);
        return GsonProvider.get().fromJson(json, CreatePaymentRequest.class);
    }

    private static String getOtherSignature(Set<String> sigs, String baseline) {
        for (String s : sigs) {
            if (!s.equals(baseline)) return s;
        }
        return "none";
    }

    private static void assertFieldOrder(String json, String field1, String field2) {
        int idx1 = json.indexOf("\"" + field1 + "\"");
        int idx2 = json.indexOf("\"" + field2 + "\"");
        assertTrue("字段 '" + field1 + "' 应在 '" + field2 + "' 之前"
                + " (idx1=" + idx1 + ", idx2=" + idx2 + "), JSON: " + json, idx1 < idx2);
    }
}

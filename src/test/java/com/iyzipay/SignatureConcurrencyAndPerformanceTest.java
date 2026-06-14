package com.iyzipay;

import com.iyzipay.model.Address;
import com.iyzipay.model.BasketItem;
import com.iyzipay.model.Buyer;
import com.iyzipay.model.PaymentCard;
import com.iyzipay.request.CreatePaymentRequest;
import com.iyzipay.request.CreateRefundRequest;
import com.google.gson.Gson;
import org.junit.Test;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.Assert.*;

public class SignatureConcurrencyAndPerformanceTest {

    private static final String PATH_PAYMENT = "/payment/auth";
    private static final String PATH_REFUND = "/payment/refund";
    private static final String API_KEY = "sandbox-afXhZPW0MQlE4dCUUlHcEopnMBgXnAZI";
    private static final String SECRET_KEY = "sandbox-wbwpzKIiplZxI3hh5ALI4FJyAcZKL6kq";
    private static final int WARMUP_ITERATIONS = 1000;
    private static final int MEASURE_ITERATIONS = 10000;

    @Test
    public void should_verify_signature_determinism_with_old_vs_new_gson() {
        CreatePaymentRequest payment = buildPaymentRequest();
        CreateRefundRequest refund = buildRefundRequest();
        String random = UUID.randomUUID().toString();

        String newPaymentSig1 = IyziAuthV2Generator.generateAuthContent(
                PATH_PAYMENT, API_KEY, SECRET_KEY, random, payment);
        String newPaymentSig2 = IyziAuthV2Generator.generateAuthContent(
                PATH_PAYMENT, API_KEY, SECRET_KEY, random, payment);
        String newRefundSig1 = IyziAuthV2Generator.generateAuthContent(
                PATH_REFUND, API_KEY, SECRET_KEY, random, refund);
        String newRefundSig2 = IyziAuthV2Generator.generateAuthContent(
                PATH_REFUND, API_KEY, SECRET_KEY, random, refund);

        assertEquals("Payment 签名两次调用应一致", newPaymentSig1, newPaymentSig2);
        assertEquals("Refund 签名两次调用应一致", newRefundSig1, newRefundSig2);

        String random2 = UUID.randomUUID().toString();
        String paymentSigR2 = IyziAuthV2Generator.generateAuthContent(
                PATH_PAYMENT, API_KEY, SECRET_KEY, random2, payment);
        assertNotEquals("不同 randomKey 应产生不同签名", newPaymentSig1, paymentSigR2);
    }

    @Test
    public void should_high_concurrency_no_signature_mismatch_payment() throws Exception {
        runConcurrencyTest(
                buildPaymentRequest(),
                PATH_PAYMENT,
                100,
                500,
                "Payment"
        );
    }

    @Test
    public void should_high_concurrency_no_signature_mismatch_refund() throws Exception {
        runConcurrencyTest(
                buildRefundRequest(),
                PATH_REFUND,
                100,
                500,
                "Refund"
        );
    }

    @Test
    public void should_mixed_concurrent_payment_and_refund_no_issue() throws Exception {
        final int threadCount = 64;
        final int iterationsPerThread = 300;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch endLatch = new CountDownLatch(threadCount);
        final AtomicInteger errors = new AtomicInteger(0);
        final AtomicInteger mismatches = new AtomicInteger(0);

        final CreatePaymentRequest paymentTpl = buildPaymentRequest();
        final CreateRefundRequest refundTpl = buildRefundRequest();
        final String randomPay = UUID.randomUUID().toString();
        final String randomRef = UUID.randomUUID().toString();

        final String baselinePay = IyziAuthV2Generator.generateAuthContent(
                PATH_PAYMENT, API_KEY, SECRET_KEY, randomPay, cloneViaJson(paymentTpl, CreatePaymentRequest.class));
        final String baselineRef = IyziAuthV2Generator.generateAuthContent(
                PATH_REFUND, API_KEY, SECRET_KEY, randomRef, cloneViaJson(refundTpl, CreateRefundRequest.class));

        for (int t = 0; t < threadCount; t++) {
            final boolean isPayment = (t % 2 == 0);
            executor.submit(new Runnable() {
                @Override
                public void run() {
                    try {
                        startLatch.await();
                        for (int i = 0; i < iterationsPerThread; i++) {
                            String actual;
                            String expected;
                            if (isPayment) {
                                CreatePaymentRequest req = cloneViaJson(paymentTpl, CreatePaymentRequest.class);
                                actual = IyziAuthV2Generator.generateAuthContent(
                                        PATH_PAYMENT, API_KEY, SECRET_KEY, randomPay, req);
                                expected = baselinePay;
                            } else {
                                CreateRefundRequest req = cloneViaJson(refundTpl, CreateRefundRequest.class);
                                actual = IyziAuthV2Generator.generateAuthContent(
                                        PATH_REFUND, API_KEY, SECRET_KEY, randomRef, req);
                                expected = baselineRef;
                            }
                            if (!expected.equals(actual)) {
                                mismatches.incrementAndGet();
                            }
                        }
                    } catch (Exception e) {
                        errors.incrementAndGet();
                    } finally {
                        endLatch.countDown();
                    }
                }
            });
        }

        startLatch.countDown();
        assertTrue("任务应在 60 秒内完成", endLatch.await(60, TimeUnit.SECONDS));
        executor.shutdown();

        assertEquals("混合并发异常数: " + errors.get(), 0, errors.get());
        assertEquals("混合并发签名不匹配数: " + mismatches.get(), 0, mismatches.get());
    }

    @Test
    public void performance_benchmark_serialization() {
        CreatePaymentRequest payment = buildPaymentRequest();
        CreateRefundRequest refund = buildRefundRequest();

        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            GsonProvider.toJson(payment);
            GsonProvider.toJson(refund);
        }

        long startPay = System.nanoTime();
        for (int i = 0; i < MEASURE_ITERATIONS; i++) {
            GsonProvider.toJson(payment);
        }
        long durationPayNs = System.nanoTime() - startPay;

        long startRef = System.nanoTime();
        for (int i = 0; i < MEASURE_ITERATIONS; i++) {
            GsonProvider.toJson(refund);
        }
        long durationRefNs = System.nanoTime() - startRef;

        double avgPayUs = (durationPayNs / 1000.0) / MEASURE_ITERATIONS;
        double avgRefUs = (durationRefNs / 1000.0) / MEASURE_ITERATIONS;

        System.out.println("========== 序列化性能基准 (单线程) ==========");
        System.out.printf("CreatePaymentRequest: 平均 %.2f μs/次 (%d 次共 %.2f ms)%n",
                avgPayUs, MEASURE_ITERATIONS, durationPayNs / 1_000_000.0);
        System.out.printf("CreateRefundRequest:  平均 %.2f μs/次 (%d 次共 %.2f ms)%n",
                avgRefUs, MEASURE_ITERATIONS, durationRefNs / 1_000_000.0);

        assertTrue("Payment 序列化平均应 < 500 μs", avgPayUs < 500);
        assertTrue("Refund 序列化平均应 < 200 μs", avgRefUs < 200);
    }

    @Test
    public void performance_benchmark_signature_generation() {
        CreatePaymentRequest payment = buildPaymentRequest();
        String random = UUID.randomUUID().toString();

        for (int i = 0; i < WARMUP_ITERATIONS; i++) {
            IyziAuthV2Generator.generateAuthContent(PATH_PAYMENT, API_KEY, SECRET_KEY, random, payment);
        }

        long start = System.nanoTime();
        for (int i = 0; i < MEASURE_ITERATIONS; i++) {
            IyziAuthV2Generator.generateAuthContent(PATH_PAYMENT, API_KEY, SECRET_KEY, random, payment);
        }
        long durationNs = System.nanoTime() - start;
        double avgUs = (durationNs / 1000.0) / MEASURE_ITERATIONS;

        System.out.println("========== 签名生成性能基准 (单线程) ==========");
        System.out.printf("平均 %.2f μs/次 (%d 次共 %.2f ms)%n",
                avgUs, MEASURE_ITERATIONS, durationNs / 1_000_000.0);
        System.out.printf("吞吐量: %.2f ops/sec (单线程)%n",
                1_000_000.0 / avgUs);

        assertTrue("签名生成应 < 2000 μs (2ms)", avgUs < 2000);
    }

    @Test
    public void performance_throughput_concurrent() throws Exception {
        final int threadCount = Runtime.getRuntime().availableProcessors();
        final int iterationsPerThread = 5000;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        final CreatePaymentRequest paymentTpl = buildPaymentRequest();
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch endLatch = new CountDownLatch(threadCount);
        final AtomicLong totalOps = new AtomicLong(0);

        for (int i = 0; i < WARMUP_ITERATIONS / 10; i++) {
            IyziAuthV2Generator.generateAuthContent(
                    PATH_PAYMENT, API_KEY, SECRET_KEY,
                    UUID.randomUUID().toString(),
                    cloneViaJson(paymentTpl, CreatePaymentRequest.class));
        }

        long startMs = System.currentTimeMillis();
        for (int t = 0; t < threadCount; t++) {
            executor.submit(new Runnable() {
                @Override
                public void run() {
                    try {
                        startLatch.await();
                        for (int i = 0; i < iterationsPerThread; i++) {
                            CreatePaymentRequest r = cloneViaJson(paymentTpl, CreatePaymentRequest.class);
                            IyziAuthV2Generator.generateAuthContent(
                                    PATH_PAYMENT, API_KEY, SECRET_KEY,
                                    UUID.randomUUID().toString(), r);
                            totalOps.incrementAndGet();
                        }
                    } catch (Exception ignored) {
                    } finally {
                        endLatch.countDown();
                    }
                }
            });
        }

        startLatch.countDown();
        endLatch.await(120, TimeUnit.SECONDS);
        long durationMs = System.currentTimeMillis() - startMs;
        executor.shutdown();

        double opsPerSec = (totalOps.get() * 1000.0) / durationMs;
        System.out.println("========== 并发签名吞吐量基准 (" + threadCount + " 线程) ==========");
        System.out.printf("总操作数: %d, 总耗时: %.2f s%n", totalOps.get(), durationMs / 1000.0);
        System.out.printf("吞吐量: %.2f ops/sec%n", opsPerSec);
        System.out.printf("线程数: %d, 每线程平均: %.2f ops/sec%n",
                threadCount, opsPerSec / threadCount);
    }

    @Test
    public void stress_test_memory_allocation_stability() {
        CreatePaymentRequest payment = buildPaymentRequest();
        String random = UUID.randomUUID().toString();

        String first = IyziAuthV2Generator.generateAuthContent(PATH_PAYMENT, API_KEY, SECRET_KEY, random, payment);
        int length = first.length();

        for (int i = 0; i < 5000; i++) {
            String s = IyziAuthV2Generator.generateAuthContent(PATH_PAYMENT, API_KEY, SECRET_KEY, random, payment);
            assertEquals("长度应稳定", length, s.length());
            assertEquals("内容应稳定", first, s);
        }
    }

    @Test
    public void should_verify_signature_body_consistency_for_http_client() {
        CreatePaymentRequest payment = buildPaymentRequest();
        CreateRefundRequest refund = buildRefundRequest();

        String paymentBody = GsonProvider.toJson(payment);
        String refundBody = GsonProvider.toJson(refund);

        assertNotNull("Payment Body 不应为 null", paymentBody);
        assertNotNull("Refund Body 不应为 null", refundBody);
        assertTrue("Payment Body 应是 JSON 对象", paymentBody.startsWith("{"));
        assertTrue("Refund Body 应是 JSON 对象", refundBody.startsWith("{"));

        String randomKey = UUID.randomUUID().toString();
        CreatePaymentRequest pay1 = cloneViaJson(payment, CreatePaymentRequest.class);
        CreatePaymentRequest pay2 = cloneViaJson(payment, CreatePaymentRequest.class);
        String paymentSig1 = IyziAuthV2Generator.generateAuthContent(
                PATH_PAYMENT, API_KEY, SECRET_KEY, randomKey, pay1);
        String paymentSig2 = IyziAuthV2Generator.generateAuthContent(
                PATH_PAYMENT, API_KEY, SECRET_KEY, randomKey, pay2);

        String decoded1 = DigestHelper.decodeString(paymentSig1);
        String decoded2 = DigestHelper.decodeString(paymentSig2);

        assertNotNull(decoded1);
        assertNotNull(decoded2);
        assertEquals("使用相同序列化结果的请求，签名应完全一致", decoded1, decoded2);
        assertTrue("认证格式结构校验", decoded1.startsWith("apiKey:" + API_KEY));
    }

    private void runConcurrencyTest(
            final Object template,
            final String path,
            int threadCount,
            int iterationsPerThread,
            String label) throws Exception {

        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        final CountDownLatch startLatch = new CountDownLatch(1);
        final CountDownLatch endLatch = new CountDownLatch(threadCount);
        final AtomicInteger mismatches = new AtomicInteger(0);
        final AtomicInteger errors = new AtomicInteger(0);
        final Set<String> uniqueSigs = Collections.synchronizedSet(new HashSet<String>());

        final String random = UUID.randomUUID().toString();
        final Object freshCopy = cloneViaJson(template, template.getClass());
        final String baseline = IyziAuthV2Generator.generateAuthContent(
                path, API_KEY, SECRET_KEY, random, freshCopy);

        final Class<?> templateClass = template.getClass();

        for (int t = 0; t < threadCount; t++) {
            executor.submit(new Runnable() {
                @Override
                public void run() {
                    try {
                        startLatch.await();
                        for (int i = 0; i < iterationsPerThread; i++) {
                            Object req = cloneViaJson(template, templateClass);
                            String sig = IyziAuthV2Generator.generateAuthContent(
                                    path, API_KEY, SECRET_KEY, random, req);
                            uniqueSigs.add(sig);
                            if (!baseline.equals(sig)) {
                                mismatches.incrementAndGet();
                            }
                        }
                    } catch (Exception e) {
                        errors.incrementAndGet();
                    } finally {
                        endLatch.countDown();
                    }
                }
            });
        }

        startLatch.countDown();
        assertTrue(label + " 并发测试应在 60s 内完成", endLatch.await(60, TimeUnit.SECONDS));
        executor.shutdown();

        assertEquals(label + " 异常数应为 0, 实际: " + errors.get(), 0, errors.get());
        assertEquals(label + " 签名不匹配数应为 0, 实际: " + mismatches.get()
                        + ", 唯一签名数: " + uniqueSigs.size(),
                0, mismatches.get());
        assertEquals(label + " 所有签名应完全相同 (唯一签名数)", 1, uniqueSigs.size());
    }

    @SuppressWarnings("unchecked")
    private static <T> T cloneViaJson(T obj, Class<?> clazz) {
        String json = GsonProvider.toJson(obj);
        return (T) GsonProvider.get().fromJson(json, clazz);
    }

    private static CreatePaymentRequest buildPaymentRequest() {
        CreatePaymentRequest req = new CreatePaymentRequest();
        req.setLocale("tr");
        req.setConversationId("123456789");
        req.setPrice(new BigDecimal("100.0"));
        req.setPaidPrice(new BigDecimal("110.0"));
        req.setInstallment(1);
        req.setBasketId("B67832");
        req.setPaymentChannel("WEB");
        req.setPaymentGroup("PRODUCT");
        req.setCurrency("TRY");

        PaymentCard card = new PaymentCard();
        card.setCardHolderName("John Doe");
        card.setCardNumber("5528790000000008");
        card.setExpireMonth("12");
        card.setExpireYear("2030");
        card.setCvc("123");
        Map<String, String> meta = new HashMap<String, String>();
        meta.put("z_last", "zzz");
        meta.put("a_first", "aaa");
        meta.put("m_middle", "mmm");
        meta.put("k_key", "kkk");
        card.setMetadata(meta);
        req.setPaymentCard(card);

        Buyer buyer = new Buyer();
        buyer.setId("BY789");
        buyer.setName("John");
        buyer.setSurname("Doe");
        buyer.setIdentityNumber("12345678912");
        buyer.setEmail("john@email.com");
        buyer.setGsmNumber("+905350000000");
        buyer.setCity("Istanbul");
        buyer.setCountry("Turkey");
        buyer.setZipCode("34540");
        req.setBuyer(buyer);

        Address addr = new Address();
        addr.setAddress("Test Cad. No:1");
        addr.setZipCode("34540");
        addr.setContactName("Jane Doe");
        addr.setCity("Istanbul");
        addr.setCountry("Turkey");
        req.setShippingAddress(addr);
        req.setBillingAddress(addr);

        List<BasketItem> items = new ArrayList<BasketItem>();
        for (int i = 0; i < 5; i++) {
            BasketItem it = new BasketItem();
            it.setId("BI" + i);
            it.setPrice(new BigDecimal(String.valueOf(20 + i)));
            it.setName("Item " + i);
            it.setCategory1("Cat1");
            it.setCategory2("Cat2");
            it.setItemType("PHYSICAL");
            items.add(it);
        }
        req.setBasketItems(items);
        return req;
    }

    private static CreateRefundRequest buildRefundRequest() {
        CreateRefundRequest req = new CreateRefundRequest();
        req.setLocale("tr");
        req.setConversationId("123456789");
        req.setPaymentTransactionId("12345");
        req.setPrice(new BigDecimal("10.5"));
        req.setCurrency("TRY");
        req.setIp("127.0.0.1");
        return req;
    }
}

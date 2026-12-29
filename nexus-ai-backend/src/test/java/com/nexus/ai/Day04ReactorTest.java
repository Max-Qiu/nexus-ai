package com.nexus.ai;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;
import reactor.core.publisher.Mono;
import reactor.core.publisher.SignalType;
import reactor.test.StepVerifier;
import reactor.test.scheduler.VirtualTimeScheduler;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Day 4 第一阶段：用本地客服回答观察 Reactor 的订阅、数据传递和结束方式。
 * 在 IDEA 中可按 {@link Order} 顺序运行，也可单独调试任一实验，无需 Spring 容器、网络或密钥。
 *
 * <p>前六个实验由 {@link StepVerifier} 订阅并核对信号，最后一个实验手动订阅以控制取消时机。
 * 观察 {@code doFinally} 时注意区分正常完成、异常终止和订阅者主动取消。
 */
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class Day04ReactorTest {

    /** 将同一句回答手动拆成四个片段，方便验证顺序和取消位置。片段边界与模型的 Token 边界无关。 */
    private static Flux<String> reply() {
        return Flux.just("您好，", "请提供", "订单号", "。");
    }

    /** 实验 1：Mono 最多发出一个元素。对照完整回答和空流，区分“收到内容”与“正常完成”。 */
    @Order(1)
    @Test
    void monoEmitsAtMostOneValue() {
        Mono<String> answer = Mono.just("您好，请提供订单号。");
        // create 和 expectNext 描述验证步骤，执行 verifyComplete 时才订阅并核对回答及完成信号。
        StepVerifier.create(answer.doOnNext(text -> System.out.println("完整回答：" + text))).expectNext("您好，请提供订单号。")
                .verifyComplete();

        // 空流直接发出 onComplete，连空字符串这样的元素也没有。
        StepVerifier.create(Mono.empty()).verifyComplete();
    }

    /** 实验 2：Flux 可以连续发出多个元素。此处依次收到四次 onNext，最后收到一次 onComplete。 */
    @Order(2)
    @Test
    void fluxEmitsOrderedChunks() {
        // doOnNext 在每个片段到达时打印原文，片段继续传给下游。doOnComplete 只在正常完成时执行。
        Flux<String> chunks = reply().doOnNext(text -> System.out.println("收到片段：" + text))
                .doOnComplete(() -> System.out.println("全部片段接收完毕"));

        // verifyComplete 会触发订阅，同时检查元素顺序、数量和完成信号。
        StepVerifier.create(chunks).expectNext("您好，", "请提供", "订单号", "。").verifyComplete();
    }

    /** 实验 3：同一个冷流订阅两次会分别执行两次生产逻辑。若其中包含模型请求，就可能重复计费。 */
    @Order(3)
    @Test
    void coldStreamRunsOncePerSubscription() {
        AtomicInteger calls = new AtomicInteger();
        // 在 defer 的回调内打断点：创建 cold 时不会进入，每次订阅才会创建本次使用的片段流。
        Flux<String> cold = Flux.defer(() -> {
            System.out.println("模拟模型调用次数：" + calls.incrementAndGet());
            return reply();
        });

        // calls 统计订阅触发的模拟调用次数，expectNextCount 统计每次调用发出的片段数。
        assertThat(calls.get()).isZero();
        StepVerifier.create(cold).expectNextCount(4).verifyComplete();
        assertThat(calls.get()).isOne();
        StepVerifier.create(cold).expectNextCount(4).verifyComplete();
        assertThat(calls.get()).isEqualTo(2);
    }

    /**
     * 实验 4：一次订阅同时观察逐段输出和最终全文。
     * reduce 以空字符串为初值逐段拼接，上游正常完成后才向下游发出一个结果。
     * 因此第一个 doOnNext 能看到四个片段，第二个只能看到一次全文。
     */
    @Order(4)
    @Test
    void streamAndAssembleReply() {
        long startNanos = System.nanoTime();
        // delayElements 模拟生成间隔。实际耗时受线程调度影响，测试只断言拼接结果。
        Mono<String> answer = reply().delayElements(Duration.ofMillis(250)).doOnNext(text -> {
            long elapsedMs = Duration.ofNanos(System.nanoTime() - startNanos).toMillis();
            System.out.printf("收到片段（%d ms）：%s%n", elapsedMs, text);
        }).reduce("", String::concat).doOnNext(text -> System.out.println("拼接结果：" + text));

        StepVerifier.create(answer).expectNext("您好，请提供订单号。").verifyComplete();
    }

    /** 实验 5：上游发出 onError 后，已经收到的片段仍然有效，后续片段不会再发出。 */
    @Order(5)
    @Test
    void errorStopsTheStream() {
        List<SignalType> endings = new ArrayList<>();
        // concatWith 需要前一段正常完成才会订阅下一段。Mono.error 使最后追加的文本无法发出。
        Flux<String> failed = Flux.just("您好，").concatWith(Mono.error(new IllegalStateException("模拟服务异常")))
                .concatWithValues("这段不会发出").doOnError(error -> System.out.println("观察到异常：" + error.getMessage()))
                .doFinally(endings::add);

        // doOnError 只记录异常。验证器预期收到指定错误，因此这里用 verify 而非 verifyComplete。
        StepVerifier.create(failed).expectNext("您好，").expectErrorMessage("模拟服务异常").verify();
        System.out.println("异常结束信号：" + endings);
        assertThat(endings).containsExactly(SignalType.ON_ERROR);
    }

    /** 实验 6：onErrorResume 在异常类型匹配时切换到备用流，保留已发出的问候语，接着发送降级提示。 */
    @Order(6)
    @Test
    void recoverWithFallback() {
        List<SignalType> endings = new ArrayList<>();
        Flux<String> recovered = Flux.just("您好，").concatWith(Mono.error(new IllegalStateException("模拟服务异常")))
                .onErrorResume(IllegalStateException.class, error -> Mono.just("服务暂时不可用，请稍后再试。"))
                .doOnNext(text -> System.out.println("收到片段：" + text)).doFinally(endings::add);

        // doFinally 放在 onErrorResume 之后，记录备用流正常完成的结果。移到恢复操作之前会观察到原始异常。
        StepVerifier.create(recovered).expectNext("您好，", "服务暂时不可用，请稍后再试。").verifyComplete();
        System.out.println("恢复后结束信号：" + endings);
        assertThat(endings).containsExactly(SignalType.ON_COMPLETE);
    }

    /**
     * 实验 7：模拟用户收到第二段后停止生成。取消从订阅者传向上游，订阅者不会因此收到 onComplete。
     * 本实验只验证本地订阅，真实 SSE 断开后能否取消远程请求仍需单独验证。
     */
    @Order(7)
    @Test
    void cancelAfterTwoChunks() {
        // 用独立虚拟时钟精确控制取消位置，避免依赖线程调度或 Thread.sleep。
        VirtualTimeScheduler clock = VirtualTimeScheduler.create();
        List<String> received = new ArrayList<>();
        List<SignalType> endings = new ArrayList<>();
        try {
            // subscribe 立即订阅并返回取消句柄。doOnCancel 只观察取消，doFinally 记录本次订阅的结束原因。
            Disposable subscription = reply().delayElements(Duration.ofSeconds(1), clock)
                    .doOnCancel(() -> System.out.println("用户停止生成")).doFinally(endings::add).subscribe(received::add);

            clock.advanceTimeBy(Duration.ofSeconds(2));
            assertThat(received).containsExactly("您好，", "请提供");
            // 在第三段到达前取消，再推进到原定完成时间之后，确认剩余片段不会送达。
            subscription.dispose();
            clock.advanceTimeBy(Duration.ofSeconds(5));

            System.out.printf("已收到：%s，结束信号：%s%n", received, endings);
            assertThat(received).containsExactly("您好，", "请提供");
            assertThat(endings).containsExactly(SignalType.CANCEL);
        } finally {
            // 时钟由测试自行创建，即使断言失败也要释放。这里清理的是调度器，与上面的取消订阅分开处理。
            clock.dispose();
        }
    }
}

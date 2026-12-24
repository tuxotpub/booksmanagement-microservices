package org.tuxotpub.booksmanager.common.aop;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.aop.aspectj.annotation.AspectJProxyFactory;
import org.tuxotpub.booksmanager.common.logging.CorrelationId;
import org.tuxotpub.booksmanager.common.logging.CorrelationIdFilter;

class CorrelationIdAopTest {

  private final Worker worker = proxied();

  @Test
  void withCorrelationId_setsTheEvaluatedIdOnlyDuringTheCall() {
    assertThat(worker.work(new Job(7))).isEqualTo("job-7");
    assertThat(currentId()).isNull();
  }

  @Test
  void withCorrelationId_removesTheIdIfTheMethodThrows() {
    assertThatThrownBy(() -> worker.fail(new Job(8)))
        .isInstanceOf(IllegalStateException.class)
        .hasMessage("job-8");
    assertThat(currentId()).isNull();
  }

  @Test
  void withCorrelationId_leavesOtherMethodsAlone() {
    assertThat(worker.untracked()).isNull();
  }

  private static Worker proxied() {
    AspectJProxyFactory factory = new AspectJProxyFactory(new Worker());
    factory.addAspect(new CorrelationIdAop());
    return factory.getProxy();
  }

  private static String currentId() {
    return MDC.get(CorrelationIdFilter.MDC_KEY);
  }

  record Job(int id) {}

  static class Worker {

    @CorrelationId("'job-' + #job.id")
    public String work(Job job) {
      return currentId();
    }

    @CorrelationId("'job-' + #job.id")
    public void fail(Job job) {
      throw new IllegalStateException(currentId());
    }

    public String untracked() {
      return currentId();
    }
  }
}

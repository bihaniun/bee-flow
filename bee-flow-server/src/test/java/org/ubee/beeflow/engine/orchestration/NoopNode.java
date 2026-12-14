package org.ubee.beeflow.engine.orchestration;

import org.ubee.beeflow.engine.imf.AuditEntry;
import org.ubee.beeflow.engine.imf.ImfContext;
import com.yomahub.liteflow.core.NodeComponent;
import org.springframework.stereotype.Component;

@Component("noop_a")
public class NoopNode extends NodeComponent {

  @Override
  public void process() {
    ImfContext ctx = this.getContextBean(ImfContext.class);
    ctx.appendAudit(new AuditEntry("noop_a", "OK", 0L, null));
  }
}

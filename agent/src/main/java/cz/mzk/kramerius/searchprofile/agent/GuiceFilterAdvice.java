// Inlined at the start of GuiceFilter.doFilter: when the agent answers the request itself, the
// original body (and with it Jersey) is skipped. Only Object parameters, because Byte Buddy
// resolves advice types from the agent's class loader, which can't see javax.servlet.
package cz.mzk.kramerius.searchprofile.agent;

import net.bytebuddy.asm.Advice;

public final class GuiceFilterAdvice {

    private GuiceFilterAdvice() {}

    @Advice.OnMethodEnter(skipOn = Advice.OnNonDefaultValue.class)
    static boolean enter(@Advice.Argument(0) Object request, @Advice.Argument(1) Object response) {
        return SearchProfileAgent.intercept(request, response);
    }
}

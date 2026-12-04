package am.ik.llmtoken.usage.web;

import java.util.List;

import com.google.protobuf.ExtensionRegistry;
import org.jspecify.annotations.Nullable;

import org.springframework.aot.hint.MemberCategory;
import org.springframework.aot.hint.RuntimeHints;
import org.springframework.aot.hint.RuntimeHintsRegistrar;

/**
 * JMustache reads the view records reflectively, and a native image only knows the types
 * registered here; without them every usage page renders empty in the native image while
 * the JVM tests still pass. Protobuf builds its extension registry reflectively too.
 */
class UsageRuntimeHints implements RuntimeHintsRegistrar {

	private static final List<Class<?>> VIEW_TYPES = List.of(UsageView.RangeOption.class, UsageView.Range.class,
			UsageView.TotalsView.class, UsageView.BucketView.class, UsageView.OutcomeView.class,
			UsageView.Overview.class, UsageView.Models.class, UsageView.Model.class, UsageView.Request.class,
			UsageView.HourlyWindowView.class, UsageView.WindowOption.class, UsageView.HourlyTotalsView.class,
			UsageView.Hourly.class, UsageView.Requests.class, ClusterStatus.StatusView.class);

	@Override
	public void registerHints(RuntimeHints hints, @Nullable ClassLoader classLoader) {
		for (Class<?> type : VIEW_TYPES) {
			hints.reflection().registerType(type, MemberCategory.INVOKE_PUBLIC_METHODS);
		}
		hints.reflection().registerType(ExtensionRegistry.class, MemberCategory.INVOKE_PUBLIC_METHODS);
	}

}

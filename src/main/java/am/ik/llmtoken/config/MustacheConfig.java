package am.ik.llmtoken.config;

import java.util.LinkedHashMap;
import java.util.Map;

import com.samskivert.mustache.Mustache;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.boot.mustache.servlet.view.MustacheViewResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.StringUtils;
import org.springframework.web.servlet.resource.ResourceUrlProvider;

/**
 * Adds a {@code src} lambda that rewrites static resource paths to their content-hashed
 * URLs, so that the long cache period set in the properties can be used safely.
 */
@Configuration(proxyBeanMethods = false)
class MustacheConfig {

	@Bean
	InitializingBean mustacheViewResolverCustomizer(MustacheViewResolver mustacheViewResolver,
			ResourceUrlProvider urlProvider) {
		return () -> {
			Map<String, Object> attributesMap = new LinkedHashMap<>();
			attributesMap.put("src", (Mustache.Lambda) (frag, out) -> {
				String url = frag.execute();
				String resourceUrl = urlProvider.getForLookupPath(url);
				out.write(StringUtils.hasLength(resourceUrl) ? resourceUrl : url);
			});
			mustacheViewResolver.setAttributesMap(attributesMap);
		};
	}

}

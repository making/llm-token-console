package am.ik.llmtoken;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class LlmTokenConsoleApplication {

	public static void main(String[] args) {
		SpringApplication.run(LlmTokenConsoleApplication.class, args);
	}

}

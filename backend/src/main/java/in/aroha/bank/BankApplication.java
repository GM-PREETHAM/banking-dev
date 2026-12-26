package in.aroha.bank;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

@SpringBootApplication
public class BankApplication {

	public static void main(String[] args) {
		String url = System.getenv("DATABASE_URL");
		if (url != null && !url.isBlank()) datasource(url.strip()).forEach(System::setProperty);
		SpringApplication.run(BankApplication.class, args);
	}

	/** Hosts supply postgres://user:password@host/database, which Java cannot use directly. */
	static Map<String, String> datasource(String url) {
		URI uri = URI.create(url);
		String[] user = uri.getRawUserInfo().split(":", 2);
		String query = uri.getRawQuery() == null ? "" : uri.getRawQuery() + "&";
		return Map.of(
			"spring.datasource.url", "jdbc:postgresql://" + uri.getHost() + ":" + (uri.getPort() < 0 ? 5432 : uri.getPort())
				+ uri.getRawPath() + "?" + query + "currentSchema=aroha_phase1",
			"spring.datasource.username", decode(user[0]),
			"spring.datasource.password", decode(user[1]));
	}

	private static String decode(String text) {
		return URLDecoder.decode(text.replace("+", "%2B"), StandardCharsets.UTF_8);
	}
}

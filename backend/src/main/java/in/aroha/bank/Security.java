package in.aroha.bank;

import org.springframework.context.annotation.*;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;

@Configuration
class Security {
    @Bean UserDetailsService noDefaultLogin() {
        return name -> { throw new UsernameNotFoundException("Disabled"); };
    }

    @Bean SecurityFilterChain rules(HttpSecurity http,org.springframework.jdbc.core.JdbcTemplate db,DemoMode demo) throws Exception {
        http.addFilterAfter(new Devices(db),org.springframework.security.web.servletapi.SecurityContextHolderAwareRequestFilter.class);
        // The status address stays open to plain HTTP, because hosts use it to check that the app is running.
        if(demo.online())http.redirectToHttps(r->r.requestMatchers(req->!"/api/status".equals(req.getServletPath())));
        return http.authorizeHttpRequests(a -> a
            // The end of a live connection. The request that opened it was already checked.
            .dispatcherTypeMatchers(jakarta.servlet.DispatcherType.ASYNC).permitAll()
            .requestMatchers("/", "/index.html", "/assets/**", "/api/status", "/api/token",
                "/api/register", "/api/login", "/api/verify", "/api/reset", "/api/demo").permitAll()
            .requestMatchers("/api/alerts","/api/review").hasAnyRole("ADMIN","SECURITY")
            .requestMatchers("/api/me","/api/exit","/api/revoke","/api/recovery","/api/contact","/api/confirm").authenticated()
            .requestMatchers("/api/kyc").hasRole("CUSTOMER")
            .requestMatchers("/api/cases").hasRole("STAFF")
            .requestMatchers("/api/bank/seen","/api/bank/events","/api/bank/who").hasRole("CUSTOMER")
            .requestMatchers("/api/bank").hasAnyRole("CUSTOMER","STAFF","ADMIN")
            .anyRequest().denyAll())
            .logout(l -> l.disable())
            .exceptionHandling(e -> e.authenticationEntryPoint((req,res,error)->res.setStatus(401)))
            .headers(h -> h.contentSecurityPolicy(c -> c.policyDirectives(
                "default-src 'self'; style-src 'self' 'unsafe-inline'; frame-ancestors 'none'; object-src 'none'; base-uri 'none'; form-action 'self'")))
            .build();
    }
}



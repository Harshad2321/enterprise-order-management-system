package oms;

import static oms.Db.*;

import io.swagger.v3.oas.annotations.OpenAPIDefinition;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.*;
import jakarta.servlet.*;
import jakarta.servlet.http.*;
import java.util.*;
import org.slf4j.MDC;
import org.springframework.boot.*;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.*;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.stereotype.*;
import org.springframework.transaction.annotation.*;
import org.springframework.web.filter.OncePerRequestFilter;

@SpringBootApplication
@EnableScheduling
@SecurityScheme(
  name = "session",
  type = SecuritySchemeType.HTTP,
  scheme = "bearer"
)
@OpenAPIDefinition(security = @SecurityRequirement(name = "session"))
public class Application {

  public static void main(String[] args) {
    SpringApplication.run(Application.class, args);
  }

  @Bean
  SecurityFilterChain security(HttpSecurity http, Db db) throws Exception {
    return http
      .csrf(c -> c.disable())
      .sessionManagement(s ->
        s.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
      )
      .headers(h ->
        h.contentSecurityPolicy(c ->
          c.policyDirectives(
            "default-src 'self'; style-src 'self' 'unsafe-inline'; img-src 'self' data:; frame-ancestors 'none'; base-uri 'none'"
          )
        )
      )
      .authorizeHttpRequests(a ->
        a
          .requestMatchers(
            "/",
            "/index.html",
            "/assets/**",
            "/api/register",
            "/api/login",
            "/actuator/health/**",
            "/v3/api-docs/**",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/error"
          )
          .permitAll()
          .requestMatchers("/actuator/**")
          .hasRole("ADMIN")
          .anyRequest()
          .authenticated()
      )
      .exceptionHandling(e ->
        e
          .authenticationEntryPoint((r, s, x) ->
            error(s, 401, "Please sign in again")
          )
          .accessDeniedHandler((r, s, x) -> error(s, 403, "Access denied"))
      )
      .addFilterBefore(
        new OncePerRequestFilter() {
          protected void doFilterInternal(
            HttpServletRequest r,
            HttpServletResponse s,
            FilterChain chain
          ) throws ServletException, java.io.IOException {
            String cid = UUID.randomUUID().toString();
            try (var ctx = MDC.putCloseable("correlation", cid)) {
              s.setHeader("X-Correlation-ID", cid);
              if (
                Set.of("/api/login", "/api/register").contains(
                  r.getServletPath()
                )
              ) {
                long attempts = db.id(
                  """
                  insert into auth_window values (?,date_trunc('minute',now()),1)
                  on conflict(source) do update set bucket=excluded.bucket,
                  calls=case when auth_window.bucket=excluded.bucket then auth_window.calls+1 else 1 end
                  returning calls
                  """,
                  hash(r.getRemoteAddr())
                );
                if (attempts > 30) {
                  error(s, 429, "Too many attempts. Retry next minute");
                  return;
                }
              }
              String auth = r.getHeader("Authorization");
              if (auth != null && auth.startsWith("Bearer ")) {
                String digest = hash(auth.substring(7));
                var users = db.rows(
                  "select id,role from accounts join sessions on account=id where digest=? and active and expires>now()",
                  digest
                );
                if (!users.isEmpty()) {
                  var u = users.getFirst();
                  User user = new User(num(u, "id"), u.get("role").toString());
                  SecurityContextHolder.getContext().setAuthentication(
                    new UsernamePasswordAuthenticationToken(
                      user,
                      digest,
                      List.of(new SimpleGrantedAuthority("ROLE_" + user.role()))
                    )
                  );
                }
              }
              chain.doFilter(r, s);
            }
          }
        },
        UsernamePasswordAuthenticationFilter.class
      )
      .build();
  }

  static void error(
    HttpServletResponse s,
    int code,
    String message
  ) throws java.io.IOException {
    s.setStatus(code);
    s.setContentType("application/json");
    s.getWriter().write("{\"message\":\"" + message + "\"}");
  }
}

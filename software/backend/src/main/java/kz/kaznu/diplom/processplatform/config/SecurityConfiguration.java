package kz.kaznu.diplom.processplatform.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.authentication.dao.DaoAuthenticationProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;

@Configuration
@EnableMethodSecurity
public class SecurityConfiguration {

    @Value("${process-platform.security.local-auth-enabled:false}")
    private boolean localAuthEnabled;

    @Value("${process-platform.security.local-username:student}")
    private String localUsername;

    @Value("${process-platform.security.local-password:}")
    private String localPassword;

    @Value("${process-platform.security.local-tenant:demo}")
    private String localTenant;

    @Value("${process-platform.security.metrics.username:metrics}")
    private String metricsUsername;

    @Value("${process-platform.security.metrics.password:}")
    private String metricsPassword;

    @Value("${process-platform.security.metrics.allow-anonymous:false}")
    private boolean metricsAllowAnonymous;

    @Value("${process-platform.security.cors.allowed-origins:}")
    private String corsAllowedOrigins;

    @Bean
    Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter() {
        JwtGrantedAuthoritiesConverter scopeConverter = new JwtGrantedAuthoritiesConverter();
        JwtAuthenticationConverter authenticationConverter = new JwtAuthenticationConverter();
        authenticationConverter.setJwtGrantedAuthoritiesConverter(jwt -> {
            Collection<GrantedAuthority> authorities = new ArrayList<>(scopeConverter.convert(jwt));
            Object realmAccessClaim = jwt.getClaims().get("realm_access");
            if (realmAccessClaim instanceof Map<?, ?> realmAccess
                    && realmAccess.get("roles") instanceof Collection<?> roles
                    && roles.contains("process:write")) {
                authorities.add(new SimpleGrantedAuthority("SCOPE_process:write"));
            }
            return authorities;
        });
        return authenticationConverter;
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(PasswordEncoder passwordEncoder) {
        if (!localAuthEnabled) {
            // The empty manager keeps Spring Boot from generating a default user.
            return new InMemoryUserDetailsManager();
        }
        if (localPassword == null || localPassword.isBlank()) {
            throw new IllegalStateException("LOCAL_AUTH_PASSWORD must be set when local Basic Auth is enabled");
        }
        return new InMemoryUserDetailsManager(User.withUsername(localUsername)
                .password(passwordEncoder.encode(localPassword))
                .authorities("SCOPE_process:write")
                .build());
    }

    /**
     * The Prometheus scrape endpoint has its own account, separate from API users: with a configured password
     * only that account may read it; without one it is open only if explicitly allowed (local development).
     */
    @Bean
    @Order(1)
    SecurityFilterChain metricsSecurity(HttpSecurity http, PasswordEncoder passwordEncoder) throws Exception {
        http.securityMatcher("/actuator/prometheus")
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS));
        if (!metricsPassword.isBlank()) {
            DaoAuthenticationProvider provider = new DaoAuthenticationProvider();
            provider.setPasswordEncoder(passwordEncoder);
            provider.setUserDetailsService(new InMemoryUserDetailsManager(User.withUsername(metricsUsername)
                    .password(passwordEncoder.encode(metricsPassword))
                    .authorities("METRICS")
                    .build()));
            return http.authenticationManager(new ProviderManager(provider))
                    .httpBasic(Customizer.withDefaults())
                    .authorizeHttpRequests(authorize -> authorize.anyRequest().hasAuthority("METRICS"))
                    .build();
        }
        return http.authorizeHttpRequests(authorize -> {
            if (metricsAllowAnonymous) {
                authorize.anyRequest().permitAll();
            } else {
                authorize.anyRequest().denyAll();
            }
        }).build();
    }

    @Bean
    @Order(2)
    SecurityFilterChain apiSecurity(
            HttpSecurity http,
            Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter,
            UserDetailsService userDetailsService) throws Exception {
        var security = http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers(
                                "/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness")
                        .permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/process-definitions")
                        .hasAuthority("SCOPE_process:write")
                        .requestMatchers(HttpMethod.POST, "/api/v1/tasks/**")
                        .hasAuthority("SCOPE_process:write")
                        .requestMatchers(HttpMethod.POST, "/api/v1/process-definitions/*/instances")
                        .hasAuthority("SCOPE_process:write")
                        .requestMatchers(HttpMethod.POST, "/api/v1/ai/process-drafts", "/api/v1/ai/process-drafts/**")
                        .hasAuthority("SCOPE_process:write")
                        .anyRequest().authenticated());
        List<String> origins = allowedOrigins(corsAllowedOrigins);
        if (!origins.isEmpty()) {
            security.cors(cors -> cors.configurationSource(corsSource(origins)));
        }
        if (localAuthEnabled) {
            return security.httpBasic(Customizer.withDefaults()).build();
        }
        return security.oauth2ResourceServer(resourceServer -> resourceServer.jwt(jwt -> jwt
                .jwtAuthenticationConverter(jwtAuthenticationConverter))).build();
    }

    static List<String> allowedOrigins(String commaSeparated) {
        List<String> origins = Arrays.stream(commaSeparated.split(","))
                .map(String::trim)
                .filter(origin -> !origin.isEmpty())
                .toList();
        if (origins.stream().anyMatch(origin -> origin.contains("*"))) {
            throw new IllegalStateException("CORS_ALLOWED_ORIGINS must list explicit origins; \"*\" is not allowed.");
        }
        return origins;
    }

    private static UrlBasedCorsConfigurationSource corsSource(List<String> origins) {
        CorsConfiguration configuration = new CorsConfiguration();
        configuration.setAllowedOrigins(origins);
        configuration.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE"));
        configuration.setAllowedHeaders(List.of("Authorization", "Content-Type"));
        configuration.setMaxAge(3600L);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/api/**", configuration);
        return source;
    }

}

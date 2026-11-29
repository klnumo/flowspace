package kz.kaznu.diplom.processplatform.config;

import org.springframework.core.convert.converter.Converter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AbstractAuthenticationToken;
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

import java.util.ArrayList;
import java.util.Collection;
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
        if (localAuthEnabled && (localPassword == null || localPassword.isBlank())) {
            throw new IllegalStateException("LOCAL_AUTH_PASSWORD must be set when local Basic Auth is enabled");
        }
        return new InMemoryUserDetailsManager(User.withUsername(localUsername)
                .password(passwordEncoder.encode(localPassword))
                .authorities("SCOPE_process:write")
                .build());
    }

    @Bean
    SecurityFilterChain apiSecurity(
            HttpSecurity http,
            Converter<Jwt, AbstractAuthenticationToken> jwtAuthenticationConverter,
            UserDetailsService userDetailsService) throws Exception {
        var security = http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(authorize -> authorize
                        .requestMatchers("/actuator/health").permitAll()
                        // Scrape endpoint for Prometheus. Open without auth and reachable via the published :8080
                        // (prototype): exposes only aggregate, tenant-agnostic counters. Close it at network level in prod.
                        .requestMatchers("/actuator/prometheus").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/process-definitions")
                        .hasAuthority("SCOPE_process:write")
                        .requestMatchers(HttpMethod.POST, "/api/v1/tasks/**")
                        .hasAuthority("SCOPE_process:write")
                        .requestMatchers(HttpMethod.POST, "/api/v1/process-definitions/*/instances")
                        .hasAuthority("SCOPE_process:write")
                        .requestMatchers(HttpMethod.POST, "/api/v1/ai/process-drafts", "/api/v1/ai/process-drafts/**")
                        .hasAuthority("SCOPE_process:write")
                        .anyRequest().authenticated());
        if (localAuthEnabled) {
            return security.httpBasic(Customizer.withDefaults()).build();
        }
        return security.oauth2ResourceServer(resourceServer -> resourceServer.jwt(jwt -> jwt
                .jwtAuthenticationConverter(jwtAuthenticationConverter))).build();
    }

}

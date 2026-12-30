package pl.michalbzowski.windband.adapter.in.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.security.web.csrf.CsrfTokenRepository;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * Issue #390: Spring Security materializuje token CSRF leniwie — ciasteczko
 * XSRF-TOKEN powstaje dopiero przy pierwszym dostępie do tokena. Strony bez
 * formularza th:action (np. /register) nigdy go nie dotykają, więc pierwszy
 * fetch-based POST po logowaniu przychodzi bez nagłówka i zwraca 403.
 *
 * <p>Ten filtr jawnie materializuje token przy każdym żądaniu: jeśli repozytorium
 * nie ma tokena dla żądania (brak ciasteczka), generuje go i zapisuje
 * (Set-Cookie: XSRF-TOKEN). Dzięki temu ciasteczko istnieje zanim użytkownik
 * wykona pierwszego fetch-POST-a, a JS (fetchWithToast) odczytuje je i dodaje
 * nagłówek X-XSRF-TOKEN. Rejestracja: {@code http.addFilterAfter(filtr,
 * CsrfFilter.class)} w SecurityConfig i TestSecurityConfig.</p>
 */
public class CsrfTokenMaterializationFilter extends OncePerRequestFilter {

    private final CsrfTokenRepository csrfTokenRepository;

    public CsrfTokenMaterializationFilter(CsrfTokenRepository csrfTokenRepository) {
        this.csrfTokenRepository = csrfTokenRepository;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain filterChain)
            throws ServletException, IOException {
        CsrfToken token = csrfTokenRepository.loadToken(request);
        if (token == null) {
            token = csrfTokenRepository.generateToken(request);
            csrfTokenRepository.saveToken(token, request, response);
        }
        filterChain.doFilter(request, response);
    }
}

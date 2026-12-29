package pl.michalbzowski.windband.adapter.in.web;

import java.util.UUID;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import pl.michalbzowski.windband.application.query.composition.PublicTagLinkQueryService;

/**
 * The PUBLIC tag link. {@code GET /public/tags/{token}} streams ONE real PDF containing the
 * union of all voices' page ranges under the tag (tag-level twin of
 * {@link PublicPartLinkRestController}). No session, no band id, no composition id in the URL:
 * the UUIDv4 token carries all the authorization.
 *
 * <p>Security contract mirrors the per-voice link: route under {@code /public/**} (permitAll),
 * unknown/garbage/rotated tokens → uniform 404 (non-UUID parsed defensively, never a 500),
 * no existence oracle, deliberately not a redirect to login.</p>
 */
@RestController
public class PublicTagLinkRestController {

    private final PublicTagLinkQueryService publicTagLinkQueryService;

    public PublicTagLinkRestController(PublicTagLinkQueryService publicTagLinkQueryService) {
        this.publicTagLinkQueryService = publicTagLinkQueryService;
    }

    @GetMapping("/public/tags/{token}")
    public ResponseEntity<Resource> open(@PathVariable("token") String rawToken) {
        UUID token;
        try {
            token = UUID.fromString(rawToken);
        } catch (IllegalArgumentException notAUuid) {
            // Garbage in the credential slot is indistinguishable from an unknown token.
            throw new PublicTagLinkQueryService.TokenNotFoundException();
        }
        PublicTagLinkQueryService.PublicTag tag = publicTagLinkQueryService.openByToken(token);

        String filename = PartLinkRestController.shareFilename(
                tag.compositionTitle(), tag.tagName(), tag.pageFrom(), tag.pageTo());
        String disposition = "inline; filename=\"" + PartLinkRestController.quoteRfc6266(filename) + "\"";

        HttpHeaders headers = new HttpHeaders();
        headers.add("Content-Disposition", disposition);
        headers.setCacheControl("private, no-store");   // a credential-bearing URL must not cache
        return ResponseEntity.status(HttpStatus.OK)
                .headers(headers)
                .contentType(MediaType.parseMediaType(tag.mimeType()))
                .contentLength(tag.pdfBytes().length)
                .body(new ByteArrayResource(tag.pdfBytes()));
    }
}

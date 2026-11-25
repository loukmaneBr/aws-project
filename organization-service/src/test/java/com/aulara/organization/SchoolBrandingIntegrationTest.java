package com.aulara.organization;

import com.aulara.common.security.SecurityHeaders;
import com.aulara.organization.dto.request.CreateOrganizationRequest;
import com.aulara.organization.dto.response.OrganizationResponse;
import com.aulara.organization.dto.response.PublicSchoolProfile;
import com.aulara.organization.dto.response.PublicSchoolPage;
import com.aulara.organization.security.PlatformRole;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.rabbitmq.RabbitMQContainer;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * School branding &amp; photos (V16) on real PostgreSQL + RabbitMQ (Testcontainers), through the real HTTP stack:
 *
 * <ul>
 *   <li>the branding fields round-trip on the tenant and public surfaces, and are validated SERVER-side;</li>
 *   <li>logo / cover / gallery uploads accept only real JPEG/PNG/WebP (by magic number — never the declared type),
 *       enforce the size limits, are admin-only, and are served publicly with immutable cache headers;</li>
 *   <li>replacing or removing an image retires its URL; nothing but a school's CURRENT files is ever served;</li>
 *   <li>a school can never touch, or have served under its own slug, another school's images.</li>
 * </ul>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {"eureka.client.enabled=false", "spring.jpa.hibernate.ddl-auto=validate",
                "aulara.outbox.poll-interval-ms=400"})
@Testcontainers
class SchoolBrandingIntegrationTest {

    @Container
    static PostgreSQLContainer postgres = new PostgreSQLContainer("postgres:17-alpine");
    @Container
    static RabbitMQContainer rabbit = new RabbitMQContainer("rabbitmq:3-management-alpine")
            .withStartupTimeout(java.time.Duration.ofMinutes(4));

    private static final Path MEDIA_DIR = tempDir();

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", postgres::getJdbcUrl);
        registry.add("spring.datasource.username", postgres::getUsername);
        registry.add("spring.datasource.password", postgres::getPassword);
        registry.add("spring.rabbitmq.host", rabbit::getHost);
        registry.add("spring.rabbitmq.port", rabbit::getAmqpPort);
        registry.add("spring.rabbitmq.username", rabbit::getAdminUsername);
        registry.add("spring.rabbitmq.password", rabbit::getAdminPassword);
        registry.add("aulara.media.dir", MEDIA_DIR::toString);
        registry.add("aulara.media.public-base-url", () -> "https://api.example.test");
    }

    @Autowired
    private Environment environment;

    private static Path tempDir() {
        try {
            return Files.createTempDirectory("aulara-media-test");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private RestClient rest() {
        return RestClient.builder()
                .baseUrl("http://localhost:" + environment.getProperty("local.server.port"))
                .requestFactory(new JdkClientHttpRequestFactory())
                .build();
    }

    // ------------------------------------------------------------------ branding fields

    @Test
    void brandingRoundTripsOnTheTenantAndPublicSurfaces() {
        long org = provision("brand-roundtrip", "Brand Roundtrip School");
        OrganizationResponse saved = patch(org, "ORG_ADMIN", """
                {"publicListed":true,"publicCity":"Algiers","publicDescription":"A school.",
                 "tagline":"Curious minds","publicCountry":"Algeria","publicAddress":"12 Rue Didouche",
                 "publicPhone":"+213 23 00 11 22","publicEmail":"hello@brand.test","publicWebsite":"https://brand.test",
                 "foundedYear":1998,"levels":["primary","MIDDLE","High"],"highlights":["Small classes","STEM lab"],
                 "theme":"teal"}""");

        assertThat(saved.tagline()).isEqualTo("Curious minds");
        assertThat(saved.levels()).containsExactly("Primary", "Middle", "High"); // canonical labels, order kept
        assertThat(saved.theme()).isEqualTo("teal");
        assertThat(saved.brandColor()).isNull();
        assertThat(saved.foundedYear()).isEqualTo(1998);

        PublicSchoolProfile profile = rest().get().uri("/api/public/schools/brand-roundtrip").retrieve()
                .body(PublicSchoolProfile.class);
        assertThat(profile.tagline()).isEqualTo("Curious minds");
        assertThat(profile.country()).isEqualTo("Algeria");
        assertThat(profile.address()).isEqualTo("12 Rue Didouche");
        assertThat(profile.highlights()).containsExactly("Small classes", "STEM lab");
        assertThat(profile.levels()).containsExactly("Primary", "Middle", "High");

        // The list card carries the same colour + levels, and the directory can still find the school.
        PublicSchoolPage page = rest().get().uri("/api/public/schools?q=roundtrip").retrieve()
                .body(PublicSchoolPage.class);
        assertThat(page.content()).hasSize(1);
        assertThat(page.content().get(0).theme()).isEqualTo("teal");
        assertThat(page.content().get(0).levels()).contains("Primary");

        // Switching to a custom colour clears the preset; null fields elsewhere stay untouched.
        OrganizationResponse recoloured = patch(org, "ORG_ADMIN", "{\"brandColor\":\"#A1B2C3\"}");
        assertThat(recoloured.theme()).isNull();
        assertThat(recoloured.brandColor()).isEqualTo("#a1b2c3");
        assertThat(recoloured.tagline()).isEqualTo("Curious minds");
    }

    @Test
    void invalidBrandingIsRejectedServerSide() {
        long org = provision("brand-invalid", "Brand Invalid School");
        assertThat(patchStatus(org, "{\"levels\":[\"Nursery\"]}")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(patchStatus(org, "{\"brandColor\":\"teal\"}")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(patchStatus(org, "{\"theme\":\"teal\",\"brandColor\":\"#112233\"}")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(patchStatus(org, "{\"theme\":\"Not A Preset!\"}")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(patchStatus(org, "{\"publicEmail\":\"not-an-email\"}")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(patchStatus(org, "{\"foundedYear\":1200}")).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(patchStatus(org, "{\"publicWebsite\":\"ftp://files.test\"}")).isEqualTo(HttpStatus.BAD_REQUEST);
        // And nothing was half-applied by the rejected requests.
        assertThat(tenantGet(org).levels()).isEmpty();
    }

    // ------------------------------------------------------------------ logo / cover

    @Test
    void aLogoIsUploadedServedPubliclyReplacedAndRetired() {
        long org = provision("logo-flow", "Logo Flow School"); // deliberately NOT listed: branding is public regardless
        byte[] first = png(1);

        OrganizationResponse afterUpload = upload(HttpMethod.PUT, "/api/organization/logo", org, "ORG_ADMIN", first, "logo.png");
        String firstUrl = afterUpload.logoUrl();
        assertThat(firstUrl).startsWith("https://api.example.test/api/public/media/schools/logo-flow/logo-")
                .endsWith(".png"); // ABSOLUTE, built from the configured public base URL

        // Served with no credentials at all, as immutable public content.
        ResponseEntity<byte[]> served = fetch(firstUrl);
        assertThat(served.getStatusCode()).isEqualTo(HttpStatus.OK);
        assertThat(served.getBody()).isEqualTo(first);
        assertThat(served.getHeaders().getContentType()).isEqualTo(MediaType.IMAGE_PNG);
        assertThat(served.getHeaders().getCacheControl()).contains("immutable").contains("public");
        assertThat(served.getHeaders().getFirst("X-Content-Type-Options")).isEqualTo("nosniff");

        // Replace with a JPEG: a NEW url, the old one is retired (404 even if the bytes were still on disk).
        OrganizationResponse replaced = upload(HttpMethod.PUT, "/api/organization/logo", org, "ORG_ADMIN", jpeg(2), "logo.jpg");
        assertThat(replaced.logoUrl()).isNotEqualTo(firstUrl).endsWith(".jpg");
        assertThat(fetchStatus(firstUrl)).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(fetchStatus(replaced.logoUrl())).isEqualTo(HttpStatus.OK);

        // Removing it clears the field and retires the URL.
        OrganizationResponse removed = delete("/api/organization/logo", org, "ORG_ADMIN");
        assertThat(removed.logoUrl()).isNull();
        assertThat(fetchStatus(replaced.logoUrl())).isEqualTo(HttpStatus.NOT_FOUND);
    }

    @Test
    void aCoverIsUploadedAndAppearsOnThePublicProfile() {
        long org = provision("cover-flow", "Cover Flow School");
        patch(org, "ORG_ADMIN", "{\"publicListed\":true,\"publicCity\":\"Oran\"}");
        upload(HttpMethod.PUT, "/api/organization/cover", org, "ORG_ADMIN", webp(3), "campus.webp");

        PublicSchoolProfile profile = rest().get().uri("/api/public/schools/cover-flow").retrieve()
                .body(PublicSchoolProfile.class);
        assertThat(profile.coverUrl()).contains("/schools/cover-flow/cover-").endsWith(".webp");
        assertThat(profile.logoUrl()).isNull();
        assertThat(fetchStatus(profile.coverUrl())).isEqualTo(HttpStatus.OK);
        // A conditional request for the same content-addressed URL is a 304.
        HttpStatusCode conditional = rest().get().uri(path(profile.coverUrl()))
                .header("If-None-Match", etagOf(profile.coverUrl()))
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(conditional).isEqualTo(HttpStatus.NOT_MODIFIED);
    }

    // ------------------------------------------------------------------ upload validation

    @Test
    void uploadsAreValidatedByContentSizeAndRole() {
        long org = provision("upload-rules", "Upload Rules School");

        // A text file that CLAIMS to be a PNG (name and part content-type both lie): rejected by magic number.
        assertThat(uploadStatus("/api/organization/logo", org, "ORG_ADMIN",
                "<html>not an image at all</html>".getBytes(), "logo.png")).isEqualTo(HttpStatus.BAD_REQUEST);
        // An SVG (script-capable) is not an accepted format either.
        assertThat(uploadStatus("/api/organization/cover", org, "ORG_ADMIN",
                "<svg xmlns='http://www.w3.org/2000/svg'><script>alert(1)</script></svg>".getBytes(), "x.svg"))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        // Empty file.
        assertThat(uploadStatus("/api/organization/logo", org, "ORG_ADMIN", new byte[0], "logo.png"))
                .isEqualTo(HttpStatus.BAD_REQUEST);
        // Logo over 1 MB → 413 (the cover's ceiling is 5 MB, so the same bytes are fine as a cover).
        byte[] bigLogo = png(4);
        bigLogo = Arrays.copyOf(bigLogo, 1024 * 1024 + 1);
        assertThat(uploadStatus("/api/organization/logo", org, "ORG_ADMIN", bigLogo, "logo.png"))
                .isEqualTo(HttpStatus.CONTENT_TOO_LARGE);
        assertThat(uploadStatus("/api/organization/cover", org, "ORG_ADMIN", bigLogo, "cover.png")).isEqualTo(HttpStatus.OK);
        // Only the owner / an admin may change branding.
        assertThat(uploadStatus("/api/organization/logo", org, "TEACHER", png(5), "logo.png")).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(uploadStatus("/api/organization/logo", org, "PARENT", png(5), "logo.png")).isEqualTo(HttpStatus.FORBIDDEN);
        // No multipart 'file' part at all.
        HttpStatusCode noPart = rest().put().uri("/api/organization/logo").headers(h -> tenant(h, org, "ORG_ADMIN"))
                .contentType(MediaType.MULTIPART_FORM_DATA).body(new LinkedMultiValueMap<String, Object>())
                .exchange((rq, rs) -> rs.getStatusCode());
        assertThat(noPart).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(tenantGet(org).logoUrl()).isNull(); // every rejected upload left no trace
    }

    // ------------------------------------------------------------------ gallery

    @Test
    void theGalleryAcceptsAtMostEightPhotosAndLetsThemBeRemoved() {
        long org = provision("gallery-flow", "Gallery Flow School");
        OrganizationResponse last = null;
        for (int i = 0; i < 8; i++) {
            last = upload(HttpMethod.POST, "/api/organization/gallery", org, "ORG_ADMIN", jpeg(100 + i), "p" + i + ".jpg");
        }
        assertThat(last.gallery()).hasSize(8);
        assertThat(uploadStatus(HttpMethod.POST, "/api/organization/gallery", org, "ORG_ADMIN", jpeg(999), "p9.jpg"))
                .isEqualTo(HttpStatus.CONFLICT); // full

        String file = last.gallery().get(0).file();
        String url = last.gallery().get(0).url();
        assertThat(fetchStatus(url)).isEqualTo(HttpStatus.OK);
        OrganizationResponse afterRemove = delete("/api/organization/gallery/" + file, org, "ORG_ADMIN");
        assertThat(afterRemove.gallery()).hasSize(7);
        assertThat(fetchStatus(url)).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(deleteStatus("/api/organization/gallery/" + file, org, "ORG_ADMIN")).isEqualTo(HttpStatus.NOT_FOUND);
        // Identical bytes uploaded twice do not add a duplicate.
        upload(HttpMethod.POST, "/api/organization/gallery", org, "ORG_ADMIN", jpeg(100 + 1), "again.jpg");
        assertThat(tenantGet(org).gallery()).hasSize(7);
    }

    // ------------------------------------------------------------------ isolation

    @Test
    @Tag("tenant-isolation")
    void aSchoolCanNeverTouchOrBeServedAnotherSchoolsImages() {
        long a = provision("iso-alpha", "Iso Alpha School");
        long b = provision("iso-beta", "Iso Beta School");
        String bFile = upload(HttpMethod.POST, "/api/organization/gallery", b, "ORG_ADMIN", jpeg(50), "b.jpg")
                .gallery().get(0).file();
        String bUrl = tenantGet(b).gallery().get(0).url();

        // A's admin naming B's file deletes nothing: from A's point of view it does not exist.
        assertThat(deleteStatus("/api/organization/gallery/" + bFile, a, "ORG_ADMIN")).isEqualTo(HttpStatus.NOT_FOUND);
        assertThat(fetchStatus(bUrl)).isEqualTo(HttpStatus.OK);

        // B's file is not reachable under A's slug either (the pair must match what A currently references).
        assertThat(fetchStatus("https://api.example.test/api/public/media/schools/iso-alpha/" + bFile))
                .isEqualTo(HttpStatus.NOT_FOUND);
        // Branding written by A never appears on B.
        patch(a, "ORG_ADMIN", "{\"tagline\":\"Alpha only\"}");
        assertThat(tenantGet(b).tagline()).isNull();
    }

    @Test
    void mediaOfANonLiveSchoolIsNotServedAndBadNamesNeverReachTheFileSystem() {
        long org = provision("gone-media", "Gone Media School");
        String url = upload(HttpMethod.PUT, "/api/organization/logo", org, "ORG_ADMIN", png(7), "l.png").logoUrl();
        assertThat(fetchStatus(url)).isEqualTo(HttpStatus.OK);
        setStatus(org, "SUSPENDED");
        assertThat(fetchStatus(url)).isEqualTo(HttpStatus.NOT_FOUND);

        // Traversal and made-up names are refused before any file-system access.
        for (String bad : new String[]{"..%2F..%2Fetc%2Fpasswd", "logo-zzzzzzzz.png", "..", "logo.png", "secret.txt"}) {
            HttpStatusCode status = rest().get().uri("/api/public/media/schools/gone-media/" + bad)
                    .exchange((rq, rs) -> rs.getStatusCode());
            assertThat(status.is4xxClientError()).as(bad).isTrue();
        }
    }

    // ------------------------------------------------------------------ helpers

    private Long provision(String slug, String name) {
        return rest().post().uri("/api/platform/organizations")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .body(new CreateOrganizationRequest(slug, name, "Africa/Algiers", null))
                .retrieve().body(OrganizationResponse.class).id();
    }

    private void setStatus(long id, String status) {
        rest().patch().uri("/api/platform/organizations/" + id + "/status")
                .header(SecurityHeaders.USER_ROLE, PlatformRole.PLATFORM_ADMIN)
                .header(SecurityHeaders.USER_ID, "1")
                .contentType(MediaType.APPLICATION_JSON)
                .body("{\"status\":\"" + status + "\"}")
                .retrieve().toBodilessEntity();
    }

    private static void tenant(org.springframework.http.HttpHeaders headers, long orgId, String role) {
        headers.set(SecurityHeaders.USER_ROLE, role);
        headers.set(SecurityHeaders.USER_ID, "5");
        headers.set(SecurityHeaders.ORG_ID, String.valueOf(orgId));
    }

    private OrganizationResponse patch(long orgId, String role, String json) {
        return rest().patch().uri("/api/organization").headers(h -> tenant(h, orgId, role))
                .contentType(MediaType.APPLICATION_JSON).body(json).retrieve().body(OrganizationResponse.class);
    }

    private HttpStatusCode patchStatus(long orgId, String json) {
        return rest().patch().uri("/api/organization").headers(h -> tenant(h, orgId, "ORG_ADMIN"))
                .contentType(MediaType.APPLICATION_JSON).body(json).exchange((rq, rs) -> rs.getStatusCode());
    }

    private OrganizationResponse tenantGet(long orgId) {
        return rest().get().uri("/api/organization").headers(h -> tenant(h, orgId, "ORG_ADMIN"))
                .retrieve().body(OrganizationResponse.class);
    }

    private static MultiValueMap<String, Object> filePart(byte[] bytes, String filename) {
        MultiValueMap<String, Object> parts = new LinkedMultiValueMap<>();
        parts.add("file", new ByteArrayResource(bytes) {
            @Override
            public String getFilename() {
                return filename;
            }
        });
        return parts;
    }

    private OrganizationResponse upload(HttpMethod method, String uri, long orgId, String role, byte[] bytes, String filename) {
        return rest().method(method).uri(uri).headers(h -> tenant(h, orgId, role))
                .contentType(MediaType.MULTIPART_FORM_DATA).body(filePart(bytes, filename))
                .retrieve().body(OrganizationResponse.class);
    }

    private HttpStatusCode uploadStatus(HttpMethod method, String uri, long orgId, String role, byte[] bytes, String filename) {
        return rest().method(method).uri(uri).headers(h -> tenant(h, orgId, role))
                .contentType(MediaType.MULTIPART_FORM_DATA).body(filePart(bytes, filename))
                .exchange((rq, rs) -> rs.getStatusCode());
    }

    private HttpStatusCode uploadStatus(String uri, long orgId, String role, byte[] bytes, String filename) {
        return uploadStatus(HttpMethod.PUT, uri, orgId, role, bytes, filename);
    }

    private OrganizationResponse delete(String uri, long orgId, String role) {
        return rest().delete().uri(uri).headers(h -> tenant(h, orgId, role)).retrieve().body(OrganizationResponse.class);
    }

    private HttpStatusCode deleteStatus(String uri, long orgId, String role) {
        return rest().delete().uri(uri).headers(h -> tenant(h, orgId, role)).exchange((rq, rs) -> rs.getStatusCode());
    }

    /** The URLs in responses are absolute against the configured PUBLIC base; the test hits the same path locally. */
    private static String path(String absoluteUrl) {
        return URI.create(absoluteUrl).getRawPath();
    }

    private ResponseEntity<byte[]> fetch(String absoluteUrl) {
        return rest().get().uri(path(absoluteUrl)).retrieve().toEntity(byte[].class);
    }

    private HttpStatusCode fetchStatus(String absoluteUrl) {
        return rest().get().uri(path(absoluteUrl)).exchange((rq, rs) -> rs.getStatusCode());
    }

    private static String etagOf(String absoluteUrl) {
        String p = path(absoluteUrl);
        return "\"" + p.substring(p.lastIndexOf('/') + 1) + "\"";
    }

    // Minimal byte strings with the real magic numbers (the service sniffs, it does not decode).
    private static byte[] png(int seed) {
        byte[] b = new byte[64];
        System.arraycopy(new byte[]{(byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A}, 0, b, 0, 8);
        Arrays.fill(b, 8, b.length, (byte) seed);
        return b;
    }

    private static byte[] jpeg(int seed) {
        byte[] b = new byte[64];
        System.arraycopy(new byte[]{(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0}, 0, b, 0, 4);
        Arrays.fill(b, 4, b.length, (byte) seed);
        b[5] = (byte) (seed >> 8);
        return b;
    }

    private static byte[] webp(int seed) {
        byte[] b = new byte[64];
        System.arraycopy(new byte[]{'R', 'I', 'F', 'F', 0, 0, 0, 0, 'W', 'E', 'B', 'P'}, 0, b, 0, 12);
        Arrays.fill(b, 12, b.length, (byte) seed);
        return b;
    }
}

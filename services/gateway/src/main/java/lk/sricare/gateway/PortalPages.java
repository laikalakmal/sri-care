package lk.sricare.gateway;

import java.nio.file.Path;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
class PortalPages {
    private final Resource index;

    PortalPages(@Value("${SRI_PORTAL_DIR:/app/portal}") String portalDirectory) {
        this.index = new FileSystemResource(Path.of(portalDirectory, "index.html"));
    }

    @GetMapping(path = {"/", "/account", "/login", "/register", "/password/reset", "/services", "/alerts", "/chat",
            "/bills", "/bills/{billId}"},
            produces = MediaType.TEXT_HTML_VALUE)
    ResponseEntity<Resource> portal() {
        if (!index.isReadable()) {
            return ResponseEntity.notFound().build();
        }
        return ResponseEntity.ok(index);
    }
}

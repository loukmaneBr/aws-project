package com.aulara.organization.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.nio.file.Path;

/**
 * School branding media (logo, cover, gallery). The bytes live on a volume, never in the database.
 *
 * <ul>
 *   <li>{@code dir} — root of the media volume; a school's files are under {@code <dir>/schools/<slug>/}.</li>
 *   <li>{@code publicBaseUrl} — the browser-facing origin of the API gateway; API responses carry ABSOLUTE
 *       image URLs built from it ({@code <base>/api/public/media/schools/<slug>/<file>}).</li>
 * </ul>
 */
@Configuration
@EnableConfigurationProperties(MediaProperties.Values.class)
public class MediaProperties {

    @ConfigurationProperties(prefix = "aulara.media")
    public static class Values {
        private String dir = "./storage";
        private String publicBaseUrl = "http://localhost:8080";
        private long maxLogoBytes = 1024L * 1024;
        private long maxPhotoBytes = 5L * 1024 * 1024;
        private int maxGalleryPhotos = 8;

        public Path dirPath() {
            return Path.of(dir).toAbsolutePath().normalize();
        }

        public String getDir() {
            return dir;
        }

        public void setDir(String dir) {
            this.dir = dir;
        }

        public String getPublicBaseUrl() {
            return publicBaseUrl;
        }

        public void setPublicBaseUrl(String publicBaseUrl) {
            this.publicBaseUrl = publicBaseUrl;
        }

        public long getMaxLogoBytes() {
            return maxLogoBytes;
        }

        public void setMaxLogoBytes(long maxLogoBytes) {
            this.maxLogoBytes = maxLogoBytes;
        }

        public long getMaxPhotoBytes() {
            return maxPhotoBytes;
        }

        public void setMaxPhotoBytes(long maxPhotoBytes) {
            this.maxPhotoBytes = maxPhotoBytes;
        }

        public int getMaxGalleryPhotos() {
            return maxGalleryPhotos;
        }

        public void setMaxGalleryPhotos(int maxGalleryPhotos) {
            this.maxGalleryPhotos = maxGalleryPhotos;
        }
    }
}

import { api } from './client';


/**
 * SchoolMediaController (organization-service, `/api/organization`): a center's own logo, cover and gallery. Each function is named exactly like the
 * Java controller method. The caller must be an OWNER, or an ORG_ADMIN while the owner allows admins to edit the branding (otherwise 403). Every
 * route answers the refreshed `OrganizationResponse`, which carries the absolute image URLs. The server checks the real file type (JPEG, PNG or WebP;
 * a 400 otherwise) and the size (logo up to 1 MB, cover and gallery photos up to 5 MB; a 413 otherwise); a full gallery is a 409.
 *
 *   replaceLogo    PUT     /api/organization/logo            multipart `file`
 *   removeLogo     DELETE  /api/organization/logo
 *   replaceCover   PUT     /api/organization/cover           multipart `file`
 *   removeCover    DELETE  /api/organization/cover
 *   addPhoto       POST    /api/organization/gallery         multipart `file` → 201
 *   removePhoto    DELETE  /api/organization/gallery/{file}  the `file` name of a `GalleryPhoto`
 */

const fileForm = (file) => {
  const form = new FormData();
  form.append('file', file);
  return form;
};

export const schoolMediaApi = {
  /**
   * @param {File} file
   * @returns {Promise<OrganizationResponse>}
   */
  replaceLogo: (file) => api.put('/api/organization/logo', { form: fileForm(file) }),

  /** @returns {Promise<OrganizationResponse>} */
  removeLogo: () => api.delete('/api/organization/logo'),

  /**
   * @param {File} file
   * @returns {Promise<OrganizationResponse>}
   */
  replaceCover: (file) => api.put('/api/organization/cover', { form: fileForm(file) }),

  /** @returns {Promise<OrganizationResponse>} */
  removeCover: () => api.delete('/api/organization/cover'),

  /**
   * Adds a photo to the gallery (at most 8 by default; a full gallery is a 409).
   * @param {File} file
   * @returns {Promise<OrganizationResponse>}
   */
  addPhoto: (file) => api.post('/api/organization/gallery', { form: fileForm(file) }),

  /**
   * @param {string} file   the stored name of the photo (`GalleryPhoto.file`)
   * @returns {Promise<OrganizationResponse>}
   */
  removePhoto: (file) => api.delete(`/api/organization/gallery/${encodeURIComponent(file)}`),
};

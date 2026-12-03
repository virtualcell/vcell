/**
 * The VCell release this webapp was built for, sent to the API in the VCell-Client-Version header
 * (docs/api-style-guide.md §6.3). The image build overwrites this file with the release tag
 * (Dockerfile-webapp, build argument VCELL_VERSION); a local build reports "dev".
 */
export const clientVersion: string = 'dev';

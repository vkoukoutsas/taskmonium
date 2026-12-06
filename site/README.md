# site/

Public pages for GitHub Pages (PROD-04): `https://vkoukoutsas.github.io/taskmonium/`.

- `privacy.html`: the privacy policy. Its URL is `Links.PRIVACY_POLICY` in the app (Settings › Privacy & about,
  Health Connect rationale, onboarding) and goes into the Play Console and Health Connect declarations.
- `index.html`: a short landing page with the policy link and the contact email.

Publishing: `.github/workflows/pages.yml` uploads this folder. It runs only when started by hand (Actions › Pages ›
Run workflow); repository Settings › Pages › Source must be "GitHub Actions".

Keep the policy in step with [docs/PLAY_DECLARATIONS.md](../docs/PLAY_DECLARATIONS.md): any new permission, data
type, network use or backup change updates both, with a new effective date. The contact email is a placeholder until
PROD-11.

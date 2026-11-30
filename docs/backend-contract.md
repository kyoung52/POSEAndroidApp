# Coaching service contract

This package contains the Android client only. No running service, Google Cloud account, API key, tuned Gemini endpoint, or server implementation is included.

## HTTPS base URL

Set `pose.geminiBaseUrl` in your ignored `local.properties`, or use the `POSE_GEMINI_BASE_URL` Gradle property/environment variable. The base URL must use HTTPS and must not contain a username, password, query string or fragment. It is compiled into the APK and is not a secret.

The client appends `/api/fine-tuned-gemini` to this base URL for both live coaching and session recaps.

## Authentication integration required

`GeminiClient` accepts an optional `accessTokenProvider: suspend () -> String?`. The default is absent, so configuring a URL alone does not enable cloud requests.

Integrate the sign-in system appropriate to your service, then supply this callback when constructing `GeminiClient` in `MainActivity`. It must obtain a current, short-lived token for the signed-in user. Returning null/blank rejects the request locally. A supplied token is sent as:

```http
Authorization: Bearer <short-lived-user-token>
Content-Type: application/json
```

The server must verify the token's signature, issuer, audience and expiry, authorize the user, and enforce request quotas/rate limits. The exact token issuer/audience must match your authentication design. No sign-in UI, token refresh implementation or server-side verifier is supplied here.

Do not embed a Gemini API key, service-account key, shared password or long-lived bearer token in the Android app. Keep Gemini/Vertex credentials and any tuned model resource name on the server. Do not make your billing-backed gateway public without access controls. Budget alerts alone do not enforce a per-user usage limit.

## Request

```json
{
  "prompt": "Posture scores and a short coaching instruction, or a whole-session recap request",
  "mimeType": "image/jpeg",
  "imageBase64": "<base64-encoded-jpeg>"
}
```

Live requests carry a cropped side-view camera frame and classifier scores. Session recap requests carry a generated report graphic plus measured session totals; they do not capture an additional camera photo.

## Successful response

```json
{
  "text": "A short correction, or a session recap with practical advice."
}
```

Return nonempty plain text. The recap prompt asks for `Your session`, `Try next time`, and `One small goal`. Your model/service must handle both these report prompts and the live image-plus-score prompts. This package does not provide a fine-tuned Gemini model.

## Failure responses

Use suitable non-2xx responses for invalid input, missing/invalid authentication, forbidden users, rate limits or upstream unavailability. Avoid returning credentials, raw provider diagnostics or private infrastructure details. The client displays a readable failure and keeps local posture tracking active; report failures offer a retry.

Before enabling the service for others, test unauthorized requests, rate limits, image-size limits, cancellation, timeouts, privacy/retention handling and the model's recap quality. A local UI test or a successful build does not validate these server controls.

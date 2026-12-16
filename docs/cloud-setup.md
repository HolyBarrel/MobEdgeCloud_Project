# Cloud setup

The cloud tier of the throw API runs on Cloud Run in Milan (`europe-west8`), from the image of
`backend/Dockerfile`. Terraform in `infra/` holds every resource except the ones made by hand below.
The commands are for PowerShell on the PC, from the repo root, with the Google Cloud CLI and Terraform
installed and on `PATH`.

## One-time setup, by hand

1. Create a Google Cloud project on the billing account with the course's credit.
2. Add Firebase to the project (Firebase console: add Firebase to a Google Cloud project), with
   Google Analytics off.
3. In Firebase's Authentication, switch on the **Anonymous** sign-in method. Leave the automatic
   clean-up of anonymous accounts off.
4. Create a monthly budget for the project that excludes all credits, with mails at 10%, 50% and 90%:
   ```powershell
   gcloud services enable billingbudgets.googleapis.com --project $project
   gcloud billing budgets create --billing-account=<billing account ID> --display-name="DiscLab 50 USD" --budget-amount=50USD --calendar-period=month --filter-projects=projects/$project --credit-types-treatment=exclude-all-credits --threshold-rule=percent=0.10 --threshold-rule=percent=0.50 --threshold-rule=percent=0.90
   ```
5. Sign in, once for the CLI and once for Terraform, and set the project:
   ```powershell
   gcloud auth login
   gcloud auth application-default login
   gcloud config set project $project
   ```
6. Put the project into `infra/terraform.tfvars`, which git ignores (see
   `infra/terraform.tfvars.example`), and Firebase's web API key into `local.properties` as
   `disclab.firebaseApiKey`. The key is the one named "Browser key (auto created by Firebase)":
   ```powershell
   gcloud services api-keys list --project $project
   gcloud services api-keys get-key-string <uid> --project $project
   ```

`$project` stands for the project's ID, and `$tag` below for the image's tag, the commit's short
hash (`$tag = git rev-parse --short HEAD`).

## Deploy

1. Create the APIs, the registry and the service accounts, without the service:
   ```powershell
   terraform -chdir=infra init
   terraform -chdir=infra apply
   ```
2. Build the image in Cloud Build and push it to the registry:
   ```powershell
   gcloud builds submit backend --config backend/cloudbuild.yaml --region europe-west8 --service-account "projects/$project/serviceAccounts/disclab-build@$project.iam.gserviceaccount.com" --gcs-source-staging-dir "gs://$project-build-source/source" --substitutions "_IMAGE=europe-west8-docker.pkg.dev/$project/disclab/server:$tag"
   ```
3. Put the tag into `infra/terraform.tfvars` as `image_tag = "<tag>"`, then create or update the
   service with that image:
   ```powershell
   terraform -chdir=infra apply
   ```
   Every later apply reads the tag from `terraform.tfvars` and keeps the service; a plan that destroys
   `disclab-api` means the tag is missing there.
   `terraform -chdir=infra output service_url` prints the service's address. Only Terraform changes
   the service; a new version is steps 2 and 3 with the new commit's tag.

## Check

```powershell
tools/.venv/Scripts/python backend/cloud_smoke.py <service URL>
```

It signs in a new anonymous user and renews its ID token with the body the app sends, then checks
that `GET /v1/health` answers, that a mock throw without a token gets 401, and that the same throw
with the renewed token is computed with `tier: cloud`. The
same script checks a cloud tier on the PC:
`tools/.venv/Scripts/python backend/server.py --tier cloud --firebase-project $project --port 8001`,
then `cloud_smoke.py http://127.0.0.1:8001`.

The smoke check also saves its throw's result, saves it again unchanged (200) and with other bytes
(409), finds it in the list, reads it back, and checks that a second anonymous user gets 404. Run
against the PC's edge tier, started with
`tools/.venv/Scripts/python backend/server.py --cloud-url <service URL>`, it checks the same result
routes passed through the PC: `cloud_smoke.py http://127.0.0.1:8000`.

## Saved results

- The results live in the project's Firestore database `(default)` in `europe-west8`, as documents
  `users/{uid}/results/{throwId}`: the save body as text, its SHA-256, the creation time and the
  list's summary fields. The service reaches them through Firestore's REST API as `disclab-run`
  (`roles/datastore.user`); Firestore's rules refuse every other client, the phone included.
- The PC keeps no results. Started with `--cloud-url <service URL>` (or `$DISCLAB_CLOUD_URL`), it
  passes `/v1/results` on to the cloud with the caller's token.
- Cloud Build's uploads stage their sources in `gs://$project-build-source`, which deletes them after
  a week; the build account reads that bucket and no other.

## Load balancer, optional

`infra/load_balancer.tf` puts an external HTTPS load balancer in front of the service: a reserved
address, a serverless network endpoint group, a backend service, a URL map, an HTTPS proxy with a
Google-managed certificate, and a forwarding rule. It costs about 0.60 USD a day while it exists, so
it is off by default. The service keeps its own address beside it, and the app and the PC work with
either one.

1. Set `load_balancer = true` in `infra/terraform.tfvars` and apply. The plan adds 8 resources and
   changes none:
   ```powershell
   terraform -chdir=infra apply
   ```
   The first apply also switches the Compute Engine API on. If it says that the API isn't ready yet,
   run it again.
2. Wait for the certificate, up to an hour, until this prints `ACTIVE`:
   ```powershell
   gcloud compute ssl-certificates describe disclab-api --global --project $project --format "value(managed.status)"
   ```
   The project has no domain, so the certificate is for a name of `sslip.io`, a public DNS service
   that answers a name such as `34-120-1-2.sslip.io` with the address in it.
3. Check the cloud through it:
   ```powershell
   tools/.venv/Scripts/python backend/cloud_smoke.py (terraform -chdir=infra output -raw load_balancer_url)
   gcloud logging read 'resource.type="http_load_balancer"' --limit 5 --project $project
   ```
4. To send the app's cloud route through it, set `disclab.cloudUrl` in `local.properties` to its
   address and build the app again. The PC's server takes the same address with `--cloud-url`.

On 16 Dec 2026 the certificate was active within about 10 minutes. The detour adds about 5 ms: 30
health requests each, sent from the PC in turns, took a median of 31.0 ms through the load balancer
and 26.3 ms straight to the service.

It only answers HTTPS, because the requests carry sign-in tokens. To remove it, set
`load_balancer = false` and apply again. An app or a PC that was pointed at its address then needs the
service's own one again.

## Logs and cost

- Each request logs one JSON line (see `docs/throw-api.md`):
  ```powershell
  gcloud logging read 'resource.type="cloud_run_revision" AND resource.labels.service_name="disclab-api"' --limit 20 --project $project
  ```
- The service scales to zero and runs at most two instances. A request that finds no instance waits
  for a cold start, about 5 s: the server process starts in about 4 s, and the startup probe checks
  `/v1/health` every second. The app waits up to 30 s for an answer.
- The registry keeps the three newest images. The billing page and the budget's mails show the cost
  against the credit.

## Cleanup

After the course, once the evidence is exported:

```powershell
terraform -chdir=infra destroy
```

This removes the service, the registry with its images, the database with its results, the build's
source bucket and the service accounts; the APIs stay switched on. The project itself, Firebase and the budget are removed by hand in the console, or the
whole project is shut down with `gcloud projects delete $project`.

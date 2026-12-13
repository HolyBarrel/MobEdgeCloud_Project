# The cloud tier of DiscLab's throw API, as Cloud Run runs it.
FROM python:3.14-slim

ENV PYTHONDONTWRITEBYTECODE=1 PYTHONUNBUFFERED=1
WORKDIR /app

COPY requirements.txt requirements-cloud.txt ./
RUN pip install --no-cache-dir -r requirements.txt -r requirements-cloud.txt

COPY disclab ./disclab
COPY server.py cloud.py results.py ./

RUN useradd --system --no-create-home disclab
USER disclab

# Cloud Run sets PORT; FIREBASE_PROJECT names the project whose sign-in tokens are accepted.
CMD ["python", "server.py", "--tier", "cloud"]

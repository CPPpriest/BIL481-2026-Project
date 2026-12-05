package core;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletionStage;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/** Reads public metadata with a body-size limit and a deadline covering the entire response. */
public final class MetadataHttp {

    private MetadataHttp() {
    }

    public static HttpResponse<byte[]> fetch(HttpClient client, HttpRequest request, int maxBytes)
            throws IOException, InterruptedException {
        var pending = client.sendAsync(request, info -> new BoundedBody(maxBytes));
        long timeout = request.timeout().orElse(Duration.ofSeconds(15)).toMillis();
        try {
            return pending.get(timeout, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            throw new IOException("Metadata response timed out.", e);
        } catch (ExecutionException e) {
            if (e.getCause() instanceof IOException io) {
                throw io;
            }
            throw new IOException("Metadata request failed.", e.getCause());
        } finally {
            if (!pending.isDone()) {
                pending.cancel(true);
            }
        }
    }

    private static final class BoundedBody implements HttpResponse.BodySubscriber<byte[]> {
        private final HttpResponse.BodySubscriber<byte[]> body = HttpResponse.BodySubscribers.ofByteArray();
        private final int limit;
        private Flow.Subscription subscription;
        private long received;

        private BoundedBody(int limit) {
            this.limit = limit;
        }

        @Override
        public CompletionStage<byte[]> getBody() {
            return body.getBody();
        }

        @Override
        public void onSubscribe(Flow.Subscription next) {
            subscription = next;
            body.onSubscribe(next);
        }

        @Override
        public void onNext(List<ByteBuffer> batch) {
            for (ByteBuffer buffer : batch) {
                received += buffer.remaining();
            }
            if (received > limit) {
                subscription.cancel();
                body.onError(new IOException("Metadata response exceeded the size limit."));
            } else {
                body.onNext(batch);
            }
        }

        @Override
        public void onError(Throwable error) {
            body.onError(error);
        }

        @Override
        public void onComplete() {
            body.onComplete();
        }
    }
}

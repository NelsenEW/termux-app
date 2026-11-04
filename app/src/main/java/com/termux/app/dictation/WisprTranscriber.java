package com.termux.app.dictation;

import io.grpc.CallOptions;
import io.grpc.ManagedChannel;
import io.grpc.Metadata;
import io.grpc.MethodDescriptor;
import io.grpc.Status;
import io.grpc.okhttp.OkHttpChannelBuilder;
import io.grpc.stub.ClientCalls;
import io.grpc.stub.MetadataUtils;
import io.grpc.stub.StreamObserver;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

public final class WisprTranscriber {
    private volatile ManagedChannel active;

    public void cancel() {
        ManagedChannel channel = active;
        if (channel != null) channel.shutdownNow();
    }

    public String transcribe(String userId, String accessToken, byte[] pcm) throws Exception {
        return transcribe(userId, accessToken, pcm, () -> false);
    }

    public String transcribe(String userId, String accessToken, byte[] pcm, java.util.function.BooleanSupplier canceled) throws Exception {
        if (canceled.getAsBoolean()) throw new IOException("Dictation canceled");
        List<byte[]> requests = WisprProtocol.requests(userId, pcm);
        Metadata headers = new Metadata();
        headers.put(Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER), "Bearer " + accessToken);
        ManagedChannel channel = OkHttpChannelBuilder.forAddress("inference.wisprflow.com", 443)
            .useTransportSecurity().intercept(MetadataUtils.newAttachHeadersInterceptor(headers)).build();
        active = channel;
        CountDownLatch done = new CountDownLatch(1);
        AtomicReference<String> text = new AtomicReference<>("");
        AtomicReference<Exception> failure = new AtomicReference<>();
        MethodDescriptor<byte[], byte[]> method = MethodDescriptor.<byte[], byte[]>newBuilder()
            .setType(MethodDescriptor.MethodType.BIDI_STREAMING)
            .setFullMethodName("flow_api.v1.TranscriptionService/TranscribeStream")
            .setRequestMarshaller(new BytesMarshaller()).setResponseMarshaller(new BytesMarshaller()).build();
        try {
            if (canceled.getAsBoolean()) throw new IOException("Dictation canceled");
            StreamObserver<byte[]> request = ClientCalls.asyncBidiStreamingCall(
                channel.newCall(method, CallOptions.DEFAULT.withDeadlineAfter(60, TimeUnit.SECONDS)),
                new StreamObserver<byte[]>() {
                    @Override public void onNext(byte[] bytes) {
                        try {
                            WisprProtocol.Response response = WisprProtocol.response(bytes);
                            if (response.status == 2) failure.compareAndSet(null, new IOException("Wispr rejected this transcription"));
                            if (response.hasResult && !response.text.trim().isEmpty()) text.set(response.text.trim());
                        } catch (Exception error) { failure.compareAndSet(null, error); }
                    }
                    @Override public void onError(Throwable error) {
                        failure.compareAndSet(null, new IOException("Wispr transcription failed (" + Status.fromThrowable(error).getCode().name() + ")"));
                        done.countDown();
                    }
                    @Override public void onCompleted() { done.countDown(); }
                });
            for (byte[] bytes : requests) {
                if (canceled.getAsBoolean()) throw new IOException("Dictation canceled");
                request.onNext(bytes);
            }
            request.onCompleted();
            if (!done.await(65, TimeUnit.SECONDS)) throw new IOException("Wispr transcription timed out");
            if (failure.get() != null) throw failure.get();
            if (text.get().isEmpty()) throw new IOException("Wispr returned no transcript");
            return text.get();
        } finally {
            channel.shutdownNow();
            if (active == channel) active = null;
        }
    }

    private static final class BytesMarshaller implements MethodDescriptor.Marshaller<byte[]> {
        @Override public InputStream stream(byte[] bytes) { return new ByteArrayInputStream(bytes); }
        @Override public byte[] parse(InputStream stream) {
            try {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buffer = new byte[4096];
                int count;
                while ((count = stream.read(buffer)) != -1) {
                    if (out.size() + count > 4 * 1024 * 1024) throw new IOException("Transcription response is too large");
                    out.write(buffer, 0, count);
                }
                return out.toByteArray();
            } catch (IOException error) { throw new IllegalArgumentException("Cannot read transcription response", error); }
        }
    }
}

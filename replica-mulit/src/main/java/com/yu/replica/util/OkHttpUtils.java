package com.yu.replica.util;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import okhttp3.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.CollectionUtils;

import java.io.IOException;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * PBFT节点通信OkHttp工具类
 * 支持GET/POST请求，适配JSON格式数据交换
 */
@Component
public class OkHttpUtils {

    private final OkHttpClient okHttpClient;
    private final ObjectMapper objectMapper;

    // 注入Spring Boot默认的ObjectMapper
    @Autowired
    public OkHttpUtils(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        // 初始化OkHttpClient（配置连接池、超时时间）
        this.okHttpClient = new OkHttpClient.Builder()
                .connectTimeout(10000, TimeUnit.MILLISECONDS) // 连接超时（PBFT节点间通信建议短超时）
                .readTimeout(10000, TimeUnit.MILLISECONDS)  // 读取超时
                .writeTimeout(10000, TimeUnit.MILLISECONDS) // 写入超时
                .connectionPool(new ConnectionPool(30, 30, TimeUnit.SECONDS)) // 连接池：10个最大空闲连接，30秒空闲超时
                .retryOnConnectionFailure(false) // PBFT通信不重试（避免重复请求影响共识）
                .build();
    }

    /**
     * GET请求（无参数）
     * @param url 请求地址
     * @return 响应结果字符串
     * @throws IOException 网络异常
     */
    public String doGet(String url) throws IOException {
        return doGet(url, null);
    }

    /**
     * GET请求（带URL参数）
     * @param url 请求地址
     * @param params URL参数（key-value）
     * @return 响应结果字符串
     * @throws IOException 网络异常
     */
    public String doGet(String url, Map<String, String> params) throws IOException {
        // 构建URL参数
        HttpUrl.Builder urlBuilder = HttpUrl.parse(url).newBuilder();
        if (!CollectionUtils.isEmpty(params)) {
            for (Map.Entry<String, String> entry : params.entrySet()) {
                urlBuilder.addQueryParameter(entry.getKey(), entry.getValue());
            }
        }

        // 构建请求
        Request request = new Request.Builder()
                .url(urlBuilder.build())
                .get()
                .addHeader("Content-Type", "application/json;charset=utf-8")
                .build();

        // 执行请求并获取响应
        try (Response response = okHttpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("GET请求失败，状态码：" + response.code() + "，地址：" + url);
            }
            ResponseBody responseBody = response.body();
            return responseBody != null ? responseBody.string() : null;
        }
    }

    /**
     * POST请求（JSON格式请求体）
     * @param url 请求地址
     * @param requestBody 请求体对象（会自动序列化为JSON）
     * @return 响应结果字符串
     * @throws IOException 网络异常
     */
    public String doPostJson(String url, Object requestBody) throws IOException {
        return doPostJson(url, requestBody, null);
    }

    /**
     * POST请求（JSON格式请求体 + 自定义请求头）
     * @param url 请求地址
     * @param requestBody 请求体对象（会自动序列化为JSON）
     * @param headers 自定义请求头（如认证信息、节点ID等）
     * @return 响应结果字符串
     * @throws IOException 网络异常
     */
    public String doPostJson(String url, Object requestBody, Map<String, String> headers) throws IOException {
        // 将请求体对象序列化为JSON字符串
        String jsonBody;
        try {
            jsonBody = objectMapper.writeValueAsString(requestBody);
        } catch (JsonProcessingException e) {
            throw new IOException("请求体JSON序列化失败", e);
        }

        // 构建请求体
        MediaType mediaType = MediaType.parse("application/json;charset=utf-8");
        RequestBody body = RequestBody.create(jsonBody, mediaType);

        // 构建请求
        Request.Builder requestBuilder = new Request.Builder()
                .url(url)
                .post(body)
                .addHeader("Content-Type", "application/json;charset=utf-8");

        // 添加自定义请求头（如PBFT节点ID、签名等）
        if (!CollectionUtils.isEmpty(headers)) {
            for (Map.Entry<String, String> entry : headers.entrySet()) {
                requestBuilder.addHeader(entry.getKey(), entry.getValue());
            }
        }

        // 执行请求并获取响应
        try (Response response = okHttpClient.newCall(requestBuilder.build()).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("POST请求失败，状态码：" + response.code() + "，地址：" + url + "，请求体：" + jsonBody);
            }
            ResponseBody responseBody = response.body();
            return responseBody != null ? responseBody.string() : null;
        }
    }

    /**
     * 重载：POST请求（直接传入JSON字符串）
     * @param url 请求地址
     * @param jsonStr 已序列化的JSON字符串
     * @return 响应结果字符串
     * @throws IOException 网络异常
     */
    public String doPostJson(String url, String jsonStr) throws IOException {
        MediaType mediaType = MediaType.parse("application/json;charset=utf-8");
        RequestBody body = RequestBody.create(jsonStr, mediaType);

        Request request = new Request.Builder()
                .url(url)
                .post(body)
                .addHeader("Content-Type", "application/json;charset=utf-8")
                .build();

        try (Response response = okHttpClient.newCall(request).execute()) {
            if (!response.isSuccessful()) {
                throw new IOException("POST请求失败，状态码：" + response.code() + "，地址：" + url);
            }
            ResponseBody responseBody = response.body();
            return responseBody != null ? responseBody.string() : null;
        }
    }
}

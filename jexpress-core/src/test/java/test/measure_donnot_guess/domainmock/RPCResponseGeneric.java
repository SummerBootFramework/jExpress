/*
 * Copyright 2005-2026 Du Law Office - jExpress, The Summer Boot Framework Project
 *
 * Licensed under the Apache License, Version 2.0 (the "License");
 * you may not use this file except in compliance with the License.
 * You may obtain a copy of the License at
 *
 *     https://apache.org
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 *
 */

package test.measure_donnot_guess.domainmock;

//import com.google.gson.annotations.SerializedName;

/**
 * @author Changski Tie Zheng Zhang 张铁铮, 魏泽北, 杜旺财, 杜富贵
 */
public class RPCResponseGeneric<T> {

    public static final String SERIALIZED_NAME_TILL_ID = "tillId";
    //@SerializedName(SERIALIZED_NAME_TILL_ID)
    private Long tillId;

    public static final String SERIALIZED_NAME_SOURCE_ID = "sourceId";
    // @SerializedName(SERIALIZED_NAME_SOURCE_ID)
    private Long sourceId;

    public static final String SERIALIZED_NAME_MESSAGE_ID = "messageId";
    //@SerializedName(SERIALIZED_NAME_MESSAGE_ID)
    private Long messageId;

    public static final String SERIALIZED_NAME_HTTP_RESPONSE_CODE = "httpResponseCode";
    //@SerializedName(SERIALIZED_NAME_HTTP_RESPONSE_CODE)
    private Integer httpResponseCode;

    private String terminalTransactionType;

    public static final String SERIALIZED_NAME_RESPONSE_BODY = "responseBody";
    //@SerializedName(SERIALIZED_NAME_RESPONSE_BODY)
    private T responseBody;//Generic

    public RPCResponseGeneric() {
    }

    public Long getTillId() {
        return tillId;
    }

    public void setTillId(Long tillId) {
        this.tillId = tillId;
    }

    public Long getSourceId() {
        return sourceId;
    }

    public void setSourceId(Long sourceId) {
        this.sourceId = sourceId;
    }

    public Long getMessageId() {
        return messageId;
    }

    public void setMessageId(Long messageId) {
        this.messageId = messageId;
    }

    public Integer getHttpResponseCode() {
        return httpResponseCode;
    }

    public void setHttpResponseCode(Integer httpResponseCode) {
        this.httpResponseCode = httpResponseCode;
    }

    public String getTerminalTransactionType() {
        return terminalTransactionType;
    }

    public void setTerminalTransactionType(String terminalTransactionType) {
        this.terminalTransactionType = terminalTransactionType;
    }

    public T getResponseBody() {
        return responseBody;
    }

    public void setResponseBody(T responseBody) {
        this.responseBody = responseBody;
    }

}

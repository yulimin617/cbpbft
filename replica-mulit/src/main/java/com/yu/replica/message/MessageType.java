package com.yu.replica.message;

public class MessageType {

    public static final int REQUEST = 0;

    public static final int PREPREPARE = 1;

    public static final int PREPARE = 2;

    public static final int COMMIT = 3;

    public static final int REPLY = 4;

    public static final int VIEWCHANGE = 5;

    public static final int NEWVIEW = 6;

    public static final int TIMEOUT = 7;					//用来提醒节点超时的虚拟消息

    public static final int CLITIMEOUT = 8;					//用来提醒客户端超时的虚拟消息
}

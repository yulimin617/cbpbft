package com.yu.replica;

import com.yu.replica.common.Replica;
import com.yu.replica.util.RSAEncryptionUtil;
import jakarta.annotation.Resource;
import org.springframework.boot.CommandLineRunner;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;

import java.net.InetAddress;
import java.net.UnknownHostException;

@SpringBootApplication
public class ReplicaApplication implements CommandLineRunner {

    @Resource
    private Replica replica;

    @Resource
    private RSAEncryptionUtil encryptionUtil;

    public static void main(String[] args) {
        SpringApplication.run(ReplicaApplication.class, args);
    }

    @Override
    public void run(String... args){

        try {
            replica.setIP( InetAddress.getLocalHost().getHostAddress());
        } catch (UnknownHostException e) {
            throw new RuntimeException(e);
        }
        encryptionUtil.initialize();
        replica.register();
    }

}

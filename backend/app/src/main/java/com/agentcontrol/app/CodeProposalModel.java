package com.agentcontrol.app;

import java.io.IOException;

interface CodeProposalModel {
    String model();

    String propose(String description, String path, String source) throws IOException, InterruptedException;
}

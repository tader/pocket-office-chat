package nl.tader.chat

/** Human process connection state; cached content remains available while setup needs review. */
object ChatConnection { @Volatile var error:String?=null }
